package com.cvp.app.providers;

import com.cvp.app.audit.AuditService;
import com.cvp.app.config.ProviderProperties;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.ExternalCheckAdapter;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a bank admin does to connect a provider: enter credentials, test them, then ask a second admin to
 * approve going live. Secrets go in and never come out; only a fingerprint is shown.
 */
@Service
public class ProviderSetupService {
    private static final Logger log = LoggerFactory.getLogger(ProviderSetupService.class);

    public enum Readiness { READY, WAITING_FOR_PROVIDER }

    public record Field(String key, String label, String type, boolean required) {}

    public record Credential(UUID id, DeploymentEnvironment environment, String fingerprint, String savedBy, Instant savedAt,
                             Boolean testOk, String testMessage, Instant testedAt) {}

    public record ProviderView(ProviderId provider, ProviderId.Kind kind, boolean synthetic, boolean simulated, Readiness readiness,
                               List<DeploymentEnvironment> environments, List<Field> fields, String source, boolean live,
                               DeploymentEnvironment liveEnvironment, String liveCredentialId, Credential latest) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AuditService audit;
    private final AdapterRegistry registry;
    private final EncryptedCredentialVault vault;
    private final ProviderConfigService configs;
    private final Clock clock;
    private final boolean simulator;

    public ProviderSetupService(JdbcTemplate jdbc, PlatformTransactionManager txm, AuditService audit, AdapterRegistry registry,
                                EncryptedCredentialVault vault, ProviderConfigService configs, Clock clock, ProviderProperties props) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.audit = audit;
        this.registry = registry;
        this.vault = vault;
        this.configs = configs;
        this.clock = clock;
        this.simulator = props.simulatorUrl() != null;
    }

    @Transactional(readOnly = true)
    public List<ProviderView> list() {
        TenantContext t = TenantHolder.require();
        List<ProviderView> out = new ArrayList<>();
        for (ProviderId id : ProviderId.values()) {
            if (id.synthetic() && t.environment() == DeploymentEnvironment.PRODUCTION) continue;
            Optional<ExternalCheckAdapter<?, ?>> adapter = registry.find(id);
            var config = configs.find(id).filter(ProviderConfigService.ProviderConfig::enabled);
            boolean ready = adapter.isPresent() && adapter.get().credentialSchema().verified();
            List<DeploymentEnvironment> envs = !ready ? List.of() : adapter.get().supportedEnvironments().stream()
                    .filter(e -> ProviderConfigService.environmentAllowed(t.environment(), id, e)).sorted().toList();
            // Guessed fields are never shown: a bank should not hand over secrets for a form we made up.
            List<Field> fields = !ready ? List.of() : adapter.get().credentialSchema().fields().stream()
                    .map(f -> new Field(f.key(), f.label(), f.type().name(), f.required())).toList();
            out.add(new ProviderView(id, id.kind(), id.synthetic(), simulator && !id.synthetic() && envs.contains(DeploymentEnvironment.SANDBOX),
                    ready ? Readiness.READY : Readiness.WAITING_FOR_PROVIDER, envs, fields,
                    ready ? adapter.get().credentialSchema().sourceNote() : null, config.isPresent(),
                    config.map(ProviderConfigService.ProviderConfig::environment).orElse(null),
                    config.map(ProviderConfigService.ProviderConfig::credentialRef).orElse(null), latest(id).orElse(null)));
        }
        return out;
    }

    /** Saves a new version. A live connection keeps its current version until a second admin approves the new one. */
    @Transactional
    public Credential save(ProviderId provider, DeploymentEnvironment env, Map<String, String> entered) {
        TenantContext t = TenantHolder.require();
        var adapter = usable(provider, env);
        Map<String, String> values = new HashMap<>();
        entered.forEach((k, v) -> {
            if (v != null && !v.isBlank()) values.put(k, v.strip());
        });
        List<String> problems = adapter.credentialSchema().problems(values);
        if (!problems.isEmpty()) throw new BusinessRuleException("CREDENTIALS_INCOMPLETE", String.join("; ", problems));
        EncryptedCredentialVault.Sealed sealed = vault.seal(t.tenantId(), provider, values);
        UUID id = UUID.randomUUID();
        // Drop earlier versions that are not in use.
        jdbc.update("""
                UPDATE provider_credential SET values_enc = NULL WHERE provider = ? AND values_enc IS NOT NULL
                  AND id::text NOT IN (SELECT credential_ref FROM provider_config WHERE provider = ? AND enabled AND credential_ref IS NOT NULL)""",
                provider.name(), provider.name());
        jdbc.update("""
                INSERT INTO provider_credential (id, tenant_id, provider, environment, values_enc, fingerprint, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", id, t.tenantId().value(), provider.name(), env.name(), sealed.ciphertext(),
                sealed.fingerprint(), t.actor(), Timestamp.from(clock.instant()));
        audit.append("PROVIDER_CREDENTIAL_SAVED", "provider_credential", id, Map.of("provider", provider.name(),
                "environment", env.name(), "fingerprint", sealed.fingerprint()));
        return latest(provider).orElseThrow();
    }

    /** Tests the newest saved version. The vendor call runs outside any database transaction. */
    public ConnectionTestResult test(ProviderId provider) {
        TenantContext t = TenantHolder.require();
        Credential c = tx.execute(s -> latest(provider)).orElseThrow(
                () -> new BusinessRuleException("CREDENTIALS_MISSING", "save credentials before testing"));
        var adapter = usable(provider, c.environment());
        ConnectionTestResult r;
        try (ResolvedCredentials creds = vault.resolve(t.tenantId(), provider, c.environment(), c.id().toString())) {
            r = adapter.testConnection(t, creds);
        } catch (BusinessRuleException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("connection test error provider={} type={}", provider, e.getClass().getName());
            r = ConnectionTestResult.failed("the test could not be completed");
        }
        ConnectionTestResult result = r;
        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE provider_credential SET last_test_ok = ?, last_test_message = ?, last_test_at = ?, last_test_by = ? WHERE id = ?",
                    result.ok(), result.safeMessage(), Timestamp.from(clock.instant()), t.actor(), c.id());
            audit.append("PROVIDER_CONNECTION_TESTED", "provider_credential", c.id(), Map.of("provider", provider.name(), "ok", result.ok()));
        });
        return result;
    }

    private ExternalCheckAdapter<?, ?> usable(ProviderId provider, DeploymentEnvironment env) {
        var adapter = registry.find(provider).filter(a -> a.credentialSchema().verified()).orElseThrow(() -> new BusinessRuleException(
                "WAITING_FOR_PROVIDER", provider + " has not given us its specification yet, so do not enter credentials"));
        if (provider.synthetic()) throw new BusinessRuleException("NO_CREDENTIALS_NEEDED", "practice providers need no credentials");
        if (!adapter.supportedEnvironments().contains(env) || !ProviderConfigService.environmentAllowed(TenantHolder.require().environment(), provider, env)) {
            throw new BusinessRuleException("ENVIRONMENT_UNSUPPORTED", provider + " cannot use " + env + " for this bank");
        }
        return adapter;
    }

    private Optional<Credential> latest(ProviderId provider) {
        return jdbc.query("""
                SELECT id, environment, fingerprint, created_by, created_at, last_test_ok, last_test_message, last_test_at
                FROM provider_credential WHERE provider = ? AND values_enc IS NOT NULL ORDER BY created_at DESC LIMIT 1""",
                (rs, i) -> new Credential(rs.getObject("id", UUID.class), DeploymentEnvironment.valueOf(rs.getString("environment")),
                        rs.getString("fingerprint").substring(0, 8), rs.getString("created_by"), rs.getTimestamp("created_at").toInstant(),
                        (Boolean) rs.getObject("last_test_ok"), rs.getString("last_test_message"),
                        rs.getTimestamp("last_test_at") == null ? null : rs.getTimestamp("last_test_at").toInstant()),
                provider.name()).stream().findFirst();
    }
}
