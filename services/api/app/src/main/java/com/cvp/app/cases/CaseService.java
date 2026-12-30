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
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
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
    private final CheckPolicyService policies;

    public CaseService(JdbcTemplate jdbc, AuditService audit, ApplicantService applicants, CheckPolicyService policies) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.applicants = applicants;
        this.policies = policies;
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
        Optional<CheckPolicyService.CheckPolicy> policy = policies.forNewCase(product);
        Set<ProviderId.Kind> required = policy.map(CheckPolicyService.CheckPolicy::requiredChecks).orElse(Set.of());
        Set<ProviderId.Kind> missing = new TreeSet<>(required);
        plan.forEach(p -> missing.remove(p.kind()));
        if (!missing.isEmpty()) {
            throw new BusinessRuleException("REQUIRED_CHECK_MISSING", "the bank requires these checks for " + product + ": " + String.join(", ", CheckPolicyService.names(missing)));
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO verification_case (id, tenant_id, applicant_id, product, status, created_by, check_policy_id) "
                        + "VALUES (?, ?, ?, ?, 'AWAITING_CONSENT', ?, ?)",
                id, t.tenantId().value(), applicantId, product, t.actor(), policy.map(CheckPolicyService.CheckPolicy::id).orElse(null));
        for (PlannedCheck p : plan) {
            jdbc.update("""
                    INSERT INTO verification_check (id, tenant_id, case_id, kind, provider, purpose, mandatory, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING')""",
                    UUID.randomUUID(), t.tenantId().value(), id, p.kind().name(), p.provider().name(), p.purpose().name(),
                    p.mandatory() || required.contains(p.kind()));
        }
        audit.append("CASE_OPENED", "case", id, Map.of("applicantId", applicantId, "product", product, "checks", plan.size(),
                "policyVersion", policy.map(CheckPolicyService.CheckPolicy::version).orElse(0)));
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

    /**
     * Moves on the applicant's open cases after a withdrawal cancelled some of their checks. A case that lost
     * a mandatory check ends as WITHDRAWN: it can no longer be completed, and going on needs a new case with
     * new consent. Returns how many further checks were cancelled because their case ended.
     */
    @Transactional
    public int consentWithdrawn(UUID applicantId) {
        List<UUID> affected = jdbc.queryForList("""
                SELECT k.id FROM verification_case k
                WHERE k.applicant_id = ? AND k.status IN ('AWAITING_CONSENT', 'IN_PROGRESS')
                  AND EXISTS (SELECT 1 FROM verification_check vc WHERE vc.case_id = k.id AND vc.status = 'CANCELLED')
                ORDER BY k.id FOR UPDATE""", UUID.class, applicantId);
        int cancelled = 0;
        for (UUID caseId : affected) {
            boolean lostMandatory = !jdbc.queryForList("SELECT 1 FROM verification_check WHERE case_id = ? AND mandatory AND status = 'CANCELLED' LIMIT 1",
                    Integer.class, caseId).isEmpty();
            if (!lostMandatory) {
                reevaluate(caseId, false);
                continue;
            }
            String from = jdbc.queryForObject("SELECT status FROM verification_case WHERE id = ?", String.class, caseId);
            jdbc.update("UPDATE verification_case SET status = 'WITHDRAWN', updated_at = now() WHERE id = ?", caseId);
            cancelled += jdbc.update("UPDATE verification_check SET status = 'CANCELLED', last_error_class = 'CONSENT', "
                    + "last_error_msg = 'case ended: consent withdrawn', updated_at = now() WHERE case_id = ? AND status IN ('PENDING', 'FAILED_RETRYABLE')", caseId);
            audit.append("CASE_STATUS_CHANGED", "case", caseId, Map.of("from", from, "to", "WITHDRAWN"));
        }
        return cancelled;
    }
}
