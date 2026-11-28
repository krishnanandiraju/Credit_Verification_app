package com.cvp.core.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvp.core.tenancy.TenantId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FieldCipherTest {
    final TenantKeyProvider keys = new DerivedDevKeyProvider("0123456789abcdef0123456789abcdef".getBytes());
    final FieldCipher cipher = new FieldCipher(keys);
    final TenantId a = new TenantId(UUID.randomUUID());
    final TenantId b = new TenantId(UUID.randomUUID());

    @Test
    void roundTrips() {
        byte[] ct = cipher.encrypt(a, "applicant.pan", "ABCDE1234F");
        assertThat(cipher.decrypt(a, "applicant.pan", ct)).isEqualTo("ABCDE1234F");
        assertThat(new String(ct)).doesNotContain("ABCDE1234F");
    }

    @Test
    void randomIvGivesDifferentCiphertexts() {
        assertThat(cipher.encrypt(a, "f", "x")).isNotEqualTo(cipher.encrypt(a, "f", "x"));
    }

    @Test
    void otherTenantCannotDecrypt() {
        byte[] ct = cipher.encrypt(a, "applicant.pan", "ABCDE1234F");
        assertThatThrownBy(() -> cipher.decrypt(b, "applicant.pan", ct)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void valueMovedToAnotherColumnFails() {
        byte[] ct = cipher.encrypt(a, "applicant.pan", "ABCDE1234F");
        assertThatThrownBy(() -> cipher.decrypt(a, "applicant.mobile", ct)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tamperingDetected() {
        byte[] ct = cipher.encrypt(a, "f", "hello");
        ct[ct.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(a, "f", ct)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void blindIndexIsTenantScopedAndNormalised() {
        BlindIndex bi = new BlindIndex(keys);
        assertThat(bi.of(a, "pan", " abcde1234f ")).isEqualTo(bi.of(a, "pan", "ABCDE1234F"));
        assertThat(bi.of(a, "pan", "ABCDE1234F")).isNotEqualTo(bi.of(b, "pan", "ABCDE1234F"));
        assertThat(bi.of(a, "pan", "ABCDE1234F")).isNotEqualTo(bi.of(a, "mobile", "ABCDE1234F"));
    }
}
