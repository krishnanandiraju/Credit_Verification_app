package com.cvp.app.providers;

import com.cvp.app.approvals.ApprovalHandler;
import com.cvp.app.approvals.ApprovalService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Provider enablement per tenant. Changes go through maker-checker (two different bank admins). */
@Service
public class ProviderConfigService implements ApprovalHandler {
    public static final String TYPE = "PROVIDER_CONFIG_CHANGE";

    public record ProviderConfig(ProviderId provider, DeploymentEnvironment environment, boolean enabled, String credentialRef) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final AdapterRegistry registry;
    private final ApprovalService approvals;

    public ProviderConfigService(JdbcTemplate jdbc, AuditService audit, AdapterRegistry registry, @Lazy ApprovalService approvals) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.registry = registry;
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

    /** Validates now (fail fast) and again on apply; returns the approval request id. */
    @Transactional
    public UUID propose(ProviderId provider, DeploymentEnvironment env, boolean enabled) {
        validate(provider, env, enabled);
        return approvals.propose(TYPE, provider.name(), Map.of("provider", provider.name(), "environment", env.name(), "enabled", enabled));
    }

    @Override
    public void apply(UUID approvalId, String maker, Map<String, Object> p) {
        TenantContext t = TenantHolder.require();
        ProviderId provider = ProviderId.valueOf((String) p.get("provider"));
        DeploymentEnvironment env = DeploymentEnvironment.valueOf((String) p.get("environment"));
        boolean enabled = (Boolean) p.get("enabled");
        validate(provider, env, enabled);
        jdbc.update("""
                INSERT INTO provider_config (tenant_id, provider, environment, enabled, updated_by)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, provider) DO UPDATE
                SET environment = EXCLUDED.environment, enabled = EXCLUDED.enabled,
                    updated_by = EXCLUDED.updated_by, updated_at = now()""",
                t.tenantId().value(), provider.name(), env.name(), enabled, maker + "/" + t.actor());
        audit.append("PROVIDER_CONFIG_CHANGED", "provider_config", provider.name(),
                Map.of("environment", env.name(), "enabled", enabled, "approvalId", approvalId));
    }

    private void validate(ProviderId provider, DeploymentEnvironment env, boolean enabled) {
        TenantContext t = TenantHolder.require();
        var adapter = registry.find(provider).orElseThrow(() -> new BusinessRuleException("UNKNOWN_PROVIDER", "no adapter for " + provider));
        if (!enabled) return;
        if (provider.synthetic() && t.environment() == DeploymentEnvironment.PRODUCTION) {
            throw new BusinessRuleException("SYNTHETIC_IN_PRODUCTION", "synthetic providers cannot be enabled for a production tenant");
        }
        if (!adapter.supportedEnvironments().contains(env)) {
            throw new BusinessRuleException("ENVIRONMENT_UNSUPPORTED", provider + " does not support " + env);
        }
    }

    @Transactional(readOnly = true)
    public Optional<ProviderConfig> find(ProviderId provider) {
        return jdbc.query("SELECT provider, environment, enabled, credential_ref FROM provider_config WHERE provider = ?",
                (rs, i) -> new ProviderConfig(ProviderId.valueOf(rs.getString(1)), DeploymentEnvironment.valueOf(rs.getString(2)),
                        rs.getBoolean(3), rs.getString(4)), provider.name()).stream().findFirst();
    }
}
