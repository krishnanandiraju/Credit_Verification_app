package com.cvp.app.cases;

import com.cvp.app.applicant.ApplicantService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.consent.ConsentPurpose;
import com.cvp.core.tenancy.TenantContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CaseService {
    public record PlannedCheck(ProviderId.Kind kind, ProviderId provider, ConsentPurpose purpose, boolean mandatory) {}

    public record CheckView(UUID id, String kind, String provider, String purpose, boolean mandatory, String status,
                            int attempts, String lastErrorClass, String lastErrorMessage, String vendorRef, String rawSha256,
                            Instant completedAt, String actionUrl) {}

    public record CaseView(UUID id, UUID applicantId, String product, String status, Instant createdAt, List<CheckView> checks) {}

    static final Set<String> TERMINAL = Set.of("SUCCEEDED", "FAILED_FINAL", "CANCELLED");

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ApplicantService applicants;

    public CaseService(JdbcTemplate jdbc, AuditService audit, ApplicantService applicants) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.applicants = applicants;
    }

    @Transactional
    public UUID open(UUID applicantId, String product, List<PlannedCheck> plan) {
        TenantContext t = TenantHolder.require();
        if (!applicants.exists(applicantId)) throw new NotFoundException("applicant");
        if (plan.isEmpty()) throw new BusinessRuleException("EMPTY_CHECK_PLAN", "a case needs at least one check");
        for (PlannedCheck p : plan) {
            if (p.provider().kind() != p.kind()) {
                throw new BusinessRuleException("PROVIDER_KIND_MISMATCH", p.provider() + " is not a " + p.kind() + " provider");
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO verification_case (id, tenant_id, applicant_id, product, status, created_by) VALUES (?, ?, ?, ?, 'AWAITING_CONSENT', ?)",
                id, t.tenantId().value(), applicantId, product, t.actor());
        for (PlannedCheck p : plan) {
            jdbc.update("""
                    INSERT INTO verification_check (id, tenant_id, case_id, kind, provider, purpose, mandatory, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING')""",
                    UUID.randomUUID(), t.tenantId().value(), id, p.kind().name(), p.provider().name(), p.purpose().name(), p.mandatory());
        }
        audit.append("CASE_OPENED", "case", id, Map.of("applicantId", applicantId, "product", product, "checks", plan.size()));
        return id;
    }

    @Transactional(readOnly = true)
    public CaseView get(UUID id) {
        var cases = jdbc.query("SELECT id, applicant_id, product, status, created_at FROM verification_case WHERE id = ?",
                (rs, i) -> new CaseView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5).toInstant(), List.of()), id);
        if (cases.isEmpty()) throw new NotFoundException("case");
        var checks = jdbc.query("""
                SELECT id, kind, provider, purpose, mandatory, status, attempts, last_error_class, last_error_msg, vendor_ref,
                       raw_sha256, completed_at, action_url
                FROM verification_check WHERE case_id = ? ORDER BY kind, provider""", (rs, i) -> new CheckView(
                rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("provider"), rs.getString("purpose"),
                rs.getBoolean("mandatory"), rs.getString("status"), rs.getInt("attempts"), rs.getString("last_error_class"),
                rs.getString("last_error_msg"), rs.getString("vendor_ref"), rs.getString("raw_sha256"),
                rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant(),
                "REQUESTED".equals(rs.getString("status")) ? rs.getString("action_url") : null), id);
        CaseView c = cases.getFirst();
        return new CaseView(c.id(), c.applicantId(), c.product(), c.status(), c.createdAt(), checks);
    }

    /** AWAITING_CONSENT/IN_PROGRESS -> READY_FOR_DECISION once every mandatory check is terminal. */
    @Transactional
    public String reevaluate(UUID caseId, boolean anyCheckStarted) {
        String status = jdbc.queryForObject("SELECT status FROM verification_case WHERE id = ? FOR UPDATE", String.class, caseId);
        if (!Set.of("AWAITING_CONSENT", "IN_PROGRESS").contains(status)) return status;
        List<String> mandatory = jdbc.queryForList("SELECT status FROM verification_check WHERE case_id = ? AND mandatory", String.class, caseId);
        String next = mandatory.stream().allMatch(TERMINAL::contains) ? "READY_FOR_DECISION"
                : anyCheckStarted ? "IN_PROGRESS" : status;
        if (!next.equals(status)) {
            jdbc.update("UPDATE verification_case SET status = ?, updated_at = now() WHERE id = ?", next, caseId);
            audit.append("CASE_STATUS_CHANGED", "case", caseId, Map.of("from", status, "to", next));
        }
        return next;
    }
}
