package com.cvp.app.providers;

import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-tenant provider enablement. [TODO] maker-checker approval before a change takes effect
 * (docs/architecture/02-architecture.md §6).
 */
@Service
public class ProviderConfigService {
    public record ProviderConfig(ProviderId provider, DeploymentEnvironment environment, boolean enabled, String credentialRef) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final AdapterRegistry registry;

    public ProviderConfigService(JdbcTemplate jdbc, AuditService audit, AdapterRegistry registry) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.registry = registry;
    }

    @Transactional
    public void upsert(ProviderId provider, DeploymentEnvironment env, boolean enabled) {
        TenantContext t = TenantHolder.require();
        var adapter = registry.find(provider).orElseThrow(() -> new BusinessRuleException("UNKNOWN_PROVIDER", "no adapter for " + provider));
        if (enabled) {
            if (provider.synthetic() && t.environment() == DeploymentEnvironment.PRODUCTION) {
                throw new BusinessRuleException("SYNTHETIC_IN_PRODUCTION", "synthetic providers cannot be enabled for a production tenant");
            }
            if (!adapter.supportedEnvironments().contains(env)) {
                throw new BusinessRuleException("ENVIRONMENT_UNSUPPORTED", provider + " does not support " + env);
            }
        }
        jdbc.update("""
                INSERT INTO provider_config (tenant_id, provider, environment, enabled, updated_by)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, provider) DO UPDATE
                SET environment = EXCLUDED.environment, enabled = EXCLUDED.enabled,
                    updated_by = EXCLUDED.updated_by, updated_at = now()""",
                t.tenantId().value(), provider.name(), env.name(), enabled, t.actor());
        audit.append("PROVIDER_CONFIG_CHANGED", "provider_config", provider.name(), Map.of("environment", env.name(), "enabled", enabled));
    }

    @Transactional(readOnly = true)
    public Optional<ProviderConfig> find(ProviderId provider) {
        return jdbc.query("SELECT provider, environment, enabled, credential_ref FROM provider_config WHERE provider = ?",
                (rs, i) -> new ProviderConfig(ProviderId.valueOf(rs.getString(1)), DeploymentEnvironment.valueOf(rs.getString(2)),
                        rs.getBoolean(3), rs.getString(4)), provider.name()).stream().findFirst();
    }
}
