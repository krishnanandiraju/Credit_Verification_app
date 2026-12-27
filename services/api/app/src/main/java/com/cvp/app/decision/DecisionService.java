package com.cvp.app.decision;

import com.cvp.app.approvals.ApprovalHandler;
import com.cvp.app.approvals.ApprovalService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.decision.RecommendationEngine;
import com.cvp.core.decision.RecommendationEngine.CheckInput;
import com.cvp.core.decision.RecommendationEngine.Recommendation;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.KycResult;
import com.cvp.core.tenancy.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Case decision: a credit officer (maker) records it, a sanction authority (checker) approves.
 * The engine only recommends. Overriding the recommendation requires reason codes.
 */
@Service
public class DecisionService implements ApprovalHandler {
    public static final String TYPE = "CASE_DECISION";

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final FieldCipher cipher;
    private final ObjectMapper json;
    private final Clock clock;
    private final ApprovalService approvals;

    public DecisionService(JdbcTemplate jdbc, AuditService audit, FieldCipher cipher, ObjectMapper json, Clock clock,
                           @Lazy ApprovalService approvals) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.cipher = cipher;
        this.json = json;
        this.clock = clock;
        this.approvals = approvals;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String checkerRole() {
        return "sanction_authority";
    }

    @Transactional
    public Recommendation recommend(UUID caseId) {
        TenantContext t = TenantHolder.require();
        requireCase(caseId);
        List<CheckInput> inputs = jdbc.query("SELECT kind, mandatory, status, last_error_class, result_enc FROM verification_check WHERE case_id = ?",
                (rs, i) -> {
                    ProviderId.Kind kind = ProviderId.Kind.valueOf(rs.getString("kind"));
                    byte[] enc = rs.getBytes("result_enc");
                    Object result = enc == null ? null : parse(kind, cipher.decrypt(t.tenantId(), "check.result", enc));
                    return new CheckInput(kind, rs.getBoolean("mandatory"), rs.getString("status"), rs.getString("last_error_class"), result);
                }, caseId);
        Recommendation r = RecommendationEngine.recommend(inputs, RecommendationEngine.Policy.defaults());
        if (!policySet(caseId)) r = withoutPolicy(r);
        audit.append("RECOMMENDATION_COMPUTED", "case", caseId, Map.of("outcome", r.outcome().name(), "reasons", r.reasons()));
        return r;
    }

    private boolean policySet(UUID caseId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT check_policy_id IS NOT NULL FROM verification_case WHERE id = ?", Boolean.class, caseId));
    }

    /** The officer alone chose these checks, so clear results do not mean the bank's checks were done. */
    private static Recommendation withoutPolicy(Recommendation r) {
        if (r.outcome() == RecommendationEngine.Outcome.APPROVE) return new Recommendation(RecommendationEngine.Outcome.REFER, List.of("NO_CHECK_POLICY"));
        List<String> reasons = new ArrayList<>(r.reasons());
        reasons.add("NO_CHECK_POLICY");
        return new Recommendation(r.outcome(), reasons);
    }

    @Transactional
    public UUID propose(UUID caseId, RecommendationEngine.Outcome outcome, List<String> reasonCodes, String notes) {
        TenantContext t = TenantHolder.require();
        String status = requireCase(caseId);
        if (!"READY_FOR_DECISION".equals(status)) {
            throw new BusinessRuleException("CASE_NOT_READY", "case is " + status + "; all mandatory checks must be complete");
        }
        Recommendation rec = recommend(caseId);
        List<String> reasons = reasonCodes == null ? List.of() : reasonCodes.stream().map(s -> s.replaceAll("[^A-Z0-9_]", "")).toList();
        if (outcome != rec.outcome() && reasons.isEmpty()) {
            throw new BusinessRuleException("OVERRIDE_NEEDS_REASON", "decision differs from recommendation " + rec.outcome() + "; give reason codes");
        }
        byte[] notesEnc = notes == null ? null : cipher.encrypt(t.tenantId(), "decision.notes", notes);
        UUID approvalId = approvals.propose(TYPE, caseId.toString(), Map.of("caseId", caseId.toString(), "outcome", outcome.name(),
                "recommendation", rec.outcome().name(), "reasonCodes", reasons,
                "notesEnc", notesEnc == null ? "" : Base64.getEncoder().encodeToString(notesEnc)));
        setStatus(caseId, "READY_FOR_DECISION", "PENDING_APPROVAL");
        return approvalId;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void apply(UUID approvalId, String maker, Map<String, Object> p) {
        TenantContext t = TenantHolder.require();
        UUID caseId = UUID.fromString((String) p.get("caseId"));
        List<String> reasons = (List<String>) p.get("reasonCodes");
        String notesEnc = (String) p.get("notesEnc");
        jdbc.update("""
                INSERT INTO case_decision (id, tenant_id, case_id, approval_id, outcome, recommendation, reason_codes, notes_enc,
                                           decided_by, approved_by, decided_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::text[], ?, ?, ?, ?)""",
                UUID.randomUUID(), t.tenantId().value(), caseId, approvalId, p.get("outcome"), p.get("recommendation"),
                reasons.stream().collect(Collectors.joining(",", "{", "}")),
                notesEnc.isEmpty() ? null : Base64.getDecoder().decode(notesEnc), maker, t.actor(), Timestamp.from(clock.instant()));
        setStatus(caseId, "PENDING_APPROVAL", "DECIDED");
        audit.append("DECISION_RECORDED", "case", caseId, Map.of("outcome", p.get("outcome"), "recommendation", p.get("recommendation"),
                "maker", maker, "approvalId", approvalId));
    }

    @Override
    public void onReject(UUID approvalId, Map<String, Object> p) {
        setStatus(UUID.fromString((String) p.get("caseId")), "PENDING_APPROVAL", "READY_FOR_DECISION");
    }

    private String requireCase(UUID caseId) {
        var s = jdbc.queryForList("SELECT status FROM verification_case WHERE id = ? FOR UPDATE", String.class, caseId);
        if (s.isEmpty()) throw new NotFoundException("case");
        return s.getFirst();
    }

    private void setStatus(UUID caseId, String from, String to) {
        int n = jdbc.update("UPDATE verification_case SET status = ?, updated_at = now() WHERE id = ? AND status = ?", to, caseId, from);
        if (n != 1) throw new BusinessRuleException("CASE_STATE_CONFLICT", "case is not " + from);
        audit.append("CASE_STATUS_CHANGED", "case", caseId, Map.of("from", from, "to", to));
    }

    private Object parse(ProviderId.Kind kind, String value) {
        try {
            return switch (kind) {
                case BUREAU -> json.readValue(value, BureauReport.class);
                case KYC -> json.readValue(value, KycResult.class);
                default -> null;
            };
        } catch (Exception e) {
            throw new IllegalStateException("cannot read check result", e);
        }
    }
}
