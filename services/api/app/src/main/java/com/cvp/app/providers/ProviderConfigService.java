package com.cvp.app.providers;

import com.cvp.app.approvals.ApprovalHandler;
import com.cvp.app.approvals.ApprovalService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.HashMap;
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
        Map<String, Object> payload = new HashMap<>(Map.of("provider", provider.name(), "environment", env.name(), "enabled", enabled));
        if (enabled && !provider.synthetic()) payload.put("credentialId", testedCredential(provider, env, null));
        return approvals.propose(TYPE, provider.name(), payload);
    }

    @Override
    public void apply(UUID approvalId, String maker, Map<String, Object> p) {
        TenantContext t = TenantHolder.require();
        ProviderId provider = ProviderId.valueOf((String) p.get("provider"));
        DeploymentEnvironment env = DeploymentEnvironment.valueOf((String) p.get("environment"));
        boolean enabled = (Boolean) p.get("enabled");
        validate(provider, env, enabled);
        // The checker approves one exact version; if it was replaced since, they must look again.
        String credentialId = enabled && !provider.synthetic() ? testedCredential(provider, env, (String) p.get("credentialId")) : null;
        jdbc.update("""
                INSERT INTO provider_config (tenant_id, provider, environment, enabled, credential_ref, credential_fingerprint, updated_by)
                VALUES (?, ?, ?, ?, ?, (SELECT fingerprint FROM provider_credential WHERE id = ?::uuid), ?)
                ON CONFLICT (tenant_id, provider) DO UPDATE
                SET environment = EXCLUDED.environment, enabled = EXCLUDED.enabled,
                    credential_ref = EXCLUDED.credential_ref, credential_fingerprint = EXCLUDED.credential_fingerprint,
                    updated_by = EXCLUDED.updated_by, updated_at = now()""",
                t.tenantId().value(), provider.name(), env.name(), enabled, credentialId, credentialId, maker + "/" + t.actor());
        // Wipe every version that is no longer in use, or all of them when the provider is switched off.
        jdbc.update("UPDATE provider_credential SET values_enc = NULL WHERE provider = ? AND values_enc IS NOT NULL AND id IS DISTINCT FROM ?::uuid",
                provider.name(), credentialId);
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
        if (!environmentAllowed(t.environment(), provider, env)) {
            throw new BusinessRuleException("ENVIRONMENT_MISMATCH", "a " + t.environment() + " bank cannot use the provider's " + env + " environment");
        }
    }

    /** Live banks use live providers only, and test banks can never reach a live provider. */
    public static boolean environmentAllowed(DeploymentEnvironment bank, ProviderId provider, DeploymentEnvironment env) {
        return provider.synthetic() || (bank == DeploymentEnvironment.PRODUCTION) == (env == DeploymentEnvironment.PRODUCTION);
    }

    /** The newest saved version, which must have passed its test. expected: the version the checker was shown. */
    private String testedCredential(ProviderId provider, DeploymentEnvironment env, String expected) {
        var rows = jdbc.queryForList("SELECT id, environment, last_test_ok FROM provider_credential WHERE provider = ? AND values_enc IS NOT NULL "
                + "ORDER BY created_at DESC LIMIT 1 FOR UPDATE", provider.name());
        if (rows.isEmpty() || !env.name().equals(rows.getFirst().get("environment"))) {
            throw new BusinessRuleException("CREDENTIALS_MISSING", "save credentials for " + provider + " in " + env + " first");
        }
        String id = rows.getFirst().get("id").toString();
        if (expected != null && !expected.equals(id)) {
            throw new BusinessRuleException("CREDENTIALS_CHANGED", "the credentials were replaced after this request; reject it and ask again");
        }
        if (!Boolean.TRUE.equals(rows.getFirst().get("last_test_ok"))) {
            throw new BusinessRuleException("CONNECTION_NOT_TESTED", "the connection test must pass before going live");
        }
        return id;
    }

    @Transactional(readOnly = true)
    public Optional<ProviderConfig> find(ProviderId provider) {
        return jdbc.query("SELECT provider, environment, enabled, credential_ref FROM provider_config WHERE provider = ?",
                (rs, i) -> new ProviderConfig(ProviderId.valueOf(rs.getString(1)), DeploymentEnvironment.valueOf(rs.getString(2)),
                        rs.getBoolean(3), rs.getString(4)), provider.name()).stream().findFirst();
    }
}
