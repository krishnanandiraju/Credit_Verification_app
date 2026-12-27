package com.cvp.app.cases;

import com.cvp.app.approvals.ApprovalHandler;
import com.cvp.app.approvals.ApprovalService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The checks a bank requires for each loan type. The officer who opens a case cannot leave one out or
 * make it optional. Changes go through maker-checker and apply to cases opened afterwards.
 */
@Service
public class CheckPolicyService implements ApprovalHandler {
    public static final String TYPE = "CHECK_POLICY_CHANGE";

    public record CheckPolicy(UUID id, String product, int version, Set<ProviderId.Kind> requiredChecks, String proposedBy,
                              String approvedBy, Instant approvedAt) {}

    private static final RowMapper<CheckPolicy> ROW = (rs, i) -> new CheckPolicy(rs.getObject("id", UUID.class), rs.getString("product"),
            rs.getInt("version"), Arrays.stream((String[]) rs.getArray("required_checks").getArray()).map(ProviderId.Kind::valueOf)
                    .collect(Collectors.toCollection(TreeSet::new)),
            rs.getString("proposed_by"), rs.getString("approved_by"), rs.getTimestamp("approved_at").toInstant());

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Clock clock;
    private final ApprovalService approvals;

    public CheckPolicyService(JdbcTemplate jdbc, AuditService audit, Clock clock, @Lazy ApprovalService approvals) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.approvals = approvals;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String checkerRole() {
        return "bank_admin";
    }

    @Transactional
    public UUID propose(String product, Set<ProviderId.Kind> requiredChecks) {
        if (requiredChecks.contains(ProviderId.Kind.SMS)) throw new BusinessRuleException("NOT_A_CHECK", "SMS is not a check on the applicant");
        return approvals.propose(TYPE, product, Map.of("product", product, "requiredChecks", names(requiredChecks)));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void apply(UUID approvalId, String maker, Map<String, Object> p) {
        TenantContext t = TenantHolder.require();
        String product = (String) p.get("product");
        List<String> required = (List<String>) p.get("requiredChecks");
        int version = find(product).map(c -> c.version() + 1).orElse(1);
        jdbc.update("""
                INSERT INTO check_policy (id, tenant_id, product, version, required_checks, approval_id, proposed_by, approved_by, approved_at)
                VALUES (?, ?, ?, ?, ?::text[], ?, ?, ?, ?)""",
                UUID.randomUUID(), t.tenantId().value(), product, version, "{" + String.join(",", required) + "}", approvalId, maker, t.actor(),
                Timestamp.from(clock.instant()));
        audit.append("CHECK_POLICY_CHANGED", "check_policy", product, Map.of("version", version, "requiredChecks", required, "approvalId", approvalId));
    }

    /** The policy in force for each loan type. */
    @Transactional(readOnly = true)
    public List<CheckPolicy> current() {
        return jdbc.query("SELECT DISTINCT ON (product) * FROM check_policy ORDER BY product, version DESC", ROW);
    }

    /**
     * Empty only while the bank has set no policy at all. After that, a loan type without one is refused;
     * otherwise a case could avoid the required checks by using a different product name.
     */
    @Transactional(readOnly = true)
    public Optional<CheckPolicy> forNewCase(String product) {
        Optional<CheckPolicy> policy = find(product);
        if (policy.isEmpty() && !current().isEmpty()) {
            throw new BusinessRuleException("PRODUCT_NOT_CONFIGURED", "the bank has not set the required checks for this loan type");
        }
        return policy;
    }

    private Optional<CheckPolicy> find(String product) {
        return jdbc.query("SELECT * FROM check_policy WHERE product = ? ORDER BY version DESC LIMIT 1", ROW, product).stream().findFirst();
    }

    static List<String> names(Set<ProviderId.Kind> kinds) {
        return kinds.stream().map(Enum::name).sorted().toList();
    }
}
