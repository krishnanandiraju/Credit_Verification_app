package com.cvp.app.consent;

import com.cvp.app.applicant.ApplicantService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.cases.CaseService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.consent.ConsentPurpose;
import com.cvp.core.consent.ConsentRecord;
import com.cvp.core.tenancy.TenantContext;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsentService {
    public record NewConsent(Set<ConsentPurpose> purposes, Set<ProviderId.Kind> dataSources, String noticeVersion,
                             String language, ConsentRecord.Channel channel, Instant validUntil, String artefactSha256) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ApplicantService applicants;
    private final CaseService cases;
    private final Clock clock;

    public ConsentService(JdbcTemplate jdbc, AuditService audit, ApplicantService applicants, CaseService cases, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.applicants = applicants;
        this.cases = cases;
        this.clock = clock;
    }

    @Transactional
    public UUID record(UUID applicantId, NewConsent c) {
        TenantContext t = TenantHolder.require();
        if (!applicants.exists(applicantId)) throw new NotFoundException("applicant");
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (!c.validUntil().isAfter(now)) throw new BusinessRuleException("CONSENT_EXPIRED", "validUntil must be in the future");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO consent (id, tenant_id, applicant_id, purposes, data_sources, notice_version, language, channel,
                                     captured_by, captured_at, valid_until, artefact_hash)
                VALUES (?, ?, ?, ?::text[], ?::text[], ?, ?, ?, ?, ?, ?, ?)""",
                id, t.tenantId().value(), applicantId, pgArray(c.purposes()), pgArray(c.dataSources()), c.noticeVersion(),
                c.language(), c.channel().name(), t.actor(), Timestamp.from(now), Timestamp.from(c.validUntil()),
                c.artefactSha256().toLowerCase());
        audit.append("CONSENT_RECORDED", "consent", id, Map.of("applicantId", applicantId,
                "purposes", sorted(c.purposes()), "dataSources", sorted(c.dataSources()),
                "noticeVersion", c.noticeVersion(), "channel", c.channel().name(), "validUntil", c.validUntil().truncatedTo(ChronoUnit.SECONDS)));
        return id;
    }

    /**
     * Withdrawal is as easy as giving (DPDP s.6(4)). Pending checks covered by this consent are
     * cancelled, and a case that loses a mandatory check ends. Data the bank must retain under RBI/PMLA is not deleted here; retention handles it.
     */
    @Transactional
    public int withdraw(UUID consentId, String reason) {
        TenantContext t = TenantHolder.require();
        ConsentRecord c = find(consentId);
        if (c.withdrawnAt() != null) throw new BusinessRuleException("CONSENT_ALREADY_WITHDRAWN", "consent already withdrawn");
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        jdbc.update("UPDATE consent SET withdrawn_at = ?, withdrawn_by = ?, withdrawal_reason = ? WHERE id = ?",
                Timestamp.from(now), t.actor(), reason, consentId);
        int cancelled = jdbc.update("""
                UPDATE verification_check vc SET status = 'CANCELLED', last_error_class = 'CONSENT',
                       last_error_msg = 'consent withdrawn', updated_at = now()
                FROM verification_case k
                WHERE vc.case_id = k.id AND k.applicant_id = ? AND (vc.status IN ('PENDING', 'FAILED_RETRYABLE')
                       OR (vc.kind = 'ACCOUNT_AGGREGATOR' AND vc.status = 'REQUESTED'))
                  AND vc.kind = ANY (?::text[])""", c.applicantId(), pgArray(c.dataSources()));
        cancelled += cases.consentWithdrawn(c.applicantId());
        audit.append("CONSENT_WITHDRAWN", "consent", consentId, Map.of("checksCancelled", cancelled));
        return cancelled;
    }

    @Transactional(readOnly = true)
    public ConsentRecord find(UUID id) {
        return jdbc.query("SELECT * FROM consent WHERE id = ?", (rs, i) -> map(rs), id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("consent"));
    }

    @Transactional(readOnly = true)
    public List<ConsentRecord> forApplicant(UUID applicantId) {
        return jdbc.query("SELECT * FROM consent WHERE applicant_id = ? ORDER BY captured_at", (rs, i) -> map(rs), applicantId);
    }

    private static ConsentRecord map(ResultSet rs) throws SQLException {
        Timestamp w = rs.getTimestamp("withdrawn_at");
        return new ConsentRecord(rs.getObject("id", UUID.class),
                com.cvp.core.tenancy.TenantId.of(rs.getString("tenant_id")), rs.getObject("applicant_id", UUID.class),
                strings(rs.getArray("purposes")).stream().map(ConsentPurpose::valueOf).collect(Collectors.toSet()),
                strings(rs.getArray("data_sources")).stream().map(ProviderId.Kind::valueOf).collect(Collectors.toSet()),
                rs.getString("notice_version"), rs.getString("language"), ConsentRecord.Channel.valueOf(rs.getString("channel")),
                rs.getString("captured_by"), rs.getTimestamp("captured_at").toInstant(), rs.getTimestamp("valid_until").toInstant(),
                rs.getString("artefact_hash"), w == null ? null : w.toInstant());
    }

    private static List<String> strings(Array a) throws SQLException {
        return Arrays.asList((String[]) a.getArray());
    }

    private static List<String> sorted(Set<? extends Enum<?>> s) {
        return s.stream().map(Enum::name).sorted().toList();
    }

    static String pgArray(Set<? extends Enum<?>> s) {
        return s.stream().map(Enum::name).sorted().collect(Collectors.joining(",", "{", "}"));
    }
}
