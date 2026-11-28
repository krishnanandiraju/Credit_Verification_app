package com.cvp.core.pii;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class PiiTest {
    // Synthetic number with a valid Verhoeff check digit (computed, not a real person's Aadhaar).
    static final String AADHAAR = "23456789012" + Verhoeff.checkDigit("23456789012");

    @Test
    void masksIdentifiers() {
        String s = PiiMasker.mask("pan ABCDE1234F aadhaar " + AADHAAR + " mobile 9876543210 acct 123456789012345");
        assertThat(s).doesNotContain("ABCDE1234F", "9876543210", "123456789012345", AADHAAR.substring(0, 8))
                .contains("XXXX-XXXX-" + AADHAAR.substring(8));
    }

    @Test
    void verhoeff() {
        assertThat(Verhoeff.isValid(AADHAAR)).isTrue();
        String bad = AADHAAR.substring(0, 11) + ((AADHAAR.charAt(11) - '0' + 1) % 10);
        assertThat(Verhoeff.isValid(bad)).isFalse();
        assertThat(Verhoeff.isValidAadhaar(AADHAAR.toCharArray())).isTrue();
        assertThat(Verhoeff.isValidAadhaar("12345678901".toCharArray())).isFalse();
    }

    @Test
    void detectsPiiInNestedValues() {
        assertThat(PiiMasker.containsPiiInValues(Map.of("x", List.of("call 9876543210")))).isTrue();
        assertThat(PiiMasker.containsPiiInValues(Map.of("pan", "ABCDE1234F"))).isTrue();
    }

    @RepeatedTest(200)
    void randomIdsAndHashesNeverFlagged() {
        String hash = com.cvp.core.crypto.Hashing.sha256Hex(UUID.randomUUID().toString());
        assertThat(PiiMasker.containsPiiInValues(Map.of("id", UUID.randomUUID().toString(), "h", hash, "u", UUID.randomUUID()))).isFalse();
    }
}
