package com.cvp.app.providers;

import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.crypto.BlindIndex;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantId;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Credentials encrypted with the tenant's own data key (AES-256-GCM, bound to tenant and provider).
 * The key provider decides where that key lives: the dev provider locally, a KMS in production, where
 * the prod profile refuses to start without one. A separate secret store can replace this class.
 */
@Component
public class EncryptedCredentialVault implements CredentialVault {
    private final JdbcTemplate jdbc;
    private final FieldCipher cipher;
    private final BlindIndex hmac;
    private final ObjectMapper json;

    public EncryptedCredentialVault(JdbcTemplate jdbc, FieldCipher cipher, BlindIndex hmac, ObjectMapper json) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.hmac = hmac;
        this.json = json;
    }

    record Sealed(byte[] ciphertext, String fingerprint) {}

    Sealed seal(TenantId tenant, ProviderId provider, Map<String, String> values) {
        try {
            String text = json.writeValueAsString(new TreeMap<>(values));
            return new Sealed(cipher.encrypt(tenant, field(provider), text), hmac.of(tenant, field(provider), text));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot seal credentials");
        }
    }

    @Override
    public ResolvedCredentials resolve(TenantId tenant, ProviderId provider, DeploymentEnvironment env, String ref) {
        if (provider.synthetic()) return ResolvedCredentials.empty();
        if (!TenantHolder.require().tenantId().equals(tenant)) throw new IllegalStateException("tenant mismatch");
        byte[] enc = ref == null ? null : jdbc.query("SELECT values_enc FROM provider_credential WHERE id = ? AND provider = ? AND environment = ?",
                (rs, i) -> rs.getBytes(1), UUID.fromString(ref), provider.name(), env.name()).stream()
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (enc == null) throw new BusinessRuleException("CREDENTIALS_UNAVAILABLE", "no credentials stored for " + provider);
        try {
            Map<String, String> values = json.readValue(cipher.decrypt(tenant, field(provider), enc), new TypeReference<>() {});
            Map<String, byte[]> bytes = new HashMap<>();
            values.forEach((k, v) -> bytes.put(k, v.getBytes(StandardCharsets.UTF_8)));
            return new ResolvedCredentials(bytes, env);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot read credentials"); // no cause: it could quote the secret
        }
    }

    private static String field(ProviderId provider) {
        return "provider.credential." + provider.name();
    }
}
