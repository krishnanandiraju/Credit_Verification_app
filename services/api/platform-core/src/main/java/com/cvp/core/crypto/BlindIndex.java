package com.cvp.core.crypto;

import com.cvp.core.tenancy.TenantId;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;

/** HMAC-SHA256 blind index for exact-match lookup of encrypted fields (e.g. find applicant by PAN). */
public final class BlindIndex {
    private final TenantKeyProvider keys;

    public BlindIndex(TenantKeyProvider keys) {
        this.keys = keys;
    }

    public String of(TenantId tenant, String field, String value) {
        if (value == null) return null;
        String normalised = value.strip().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(keys.blindIndexKey(tenant));
            mac.update((field + ":").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(normalised.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
