package com.cvp.core.crypto;

import com.cvp.core.tenancy.TenantId;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Field-level encryption for C3/C4 data: AES-256-GCM with a per-tenant DEK.
 * AAD binds the ciphertext to tenant + field name, so a value copied to another tenant's row or
 * another column fails to decrypt.
 *
 * <p>Format: [1 byte format=1][4 bytes key version][12 bytes IV][ciphertext || 16 byte tag]
 */
public final class FieldCipher {
    private static final byte FORMAT = 1;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private final TenantKeyProvider keys;
    private final SecureRandom random = new SecureRandom();

    public FieldCipher(TenantKeyProvider keys) {
        this.keys = keys;
    }

    public byte[] encrypt(TenantId tenant, String field, String plaintext) {
        if (plaintext == null) return null;
        DataKey dk = keys.currentDataKey(tenant);
        byte[] iv = new byte[IV_LEN];
        random.nextBytes(iv);
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, dk.key(), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad(tenant, field));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(1 + 4 + IV_LEN + ct.length).put(FORMAT).putInt(dk.version()).put(iv).put(ct).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    public String decrypt(TenantId tenant, String field, byte[] blob) {
        if (blob == null) return null;
        ByteBuffer bb = ByteBuffer.wrap(blob);
        if (bb.get() != FORMAT) throw new IllegalArgumentException("unknown ciphertext format");
        int version = bb.getInt();
        byte[] iv = new byte[IV_LEN];
        bb.get(iv);
        byte[] ct = new byte[bb.remaining()];
        bb.get(ct);
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keys.dataKey(tenant, version).key(), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad(tenant, field));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("decryption failed (wrong tenant, field or tampered data)", e);
        }
    }

    private static byte[] aad(TenantId tenant, String field) {
        return (tenant + "|" + field).getBytes(StandardCharsets.UTF_8);
    }
}
