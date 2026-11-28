package com.cvp.core.crypto;

import com.cvp.core.tenancy.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * DEV/TEST ONLY. Derives per-tenant keys from one master secret with HMAC-SHA256 (HKDF-expand style).
 * Production uses a KMS-backed provider; the app refuses to start with this provider in the prod profile.
 */
public final class DerivedDevKeyProvider implements TenantKeyProvider {
    private static final int CURRENT_VERSION = 1;
    private final byte[] master;

    public DerivedDevKeyProvider(byte[] master) {
        if (master.length < 32) throw new IllegalArgumentException("master secret must be >= 32 bytes");
        this.master = master.clone();
    }

    @Override
    public DataKey currentDataKey(TenantId tenant) {
        return dataKey(tenant, CURRENT_VERSION);
    }

    @Override
    public DataKey dataKey(TenantId tenant, int version) {
        if (version != CURRENT_VERSION) throw new IllegalArgumentException("unknown key version " + version);
        return new DataKey(version, derive("dek:v" + version + ":" + tenant));
    }

    @Override
    public SecretKey blindIndexKey(TenantId tenant) {
        return derive("bidx:" + tenant);
    }

    private SecretKey derive(String info) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(master, "HmacSHA256"));
            byte[] out = mac.doFinal(info.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(out, "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
