package com.cvp.core.consent;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.ProviderId.Kind;
import com.cvp.core.tenancy.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConsentGateTest {
    final TenantId tenant = new TenantId(UUID.randomUUID());
    final UUID applicant = UUID.randomUUID();
    final Instant t0 = Instant.parse("2026-11-01T00:00:00Z");

    ConsentRecord consent(Set<Kind> sources, Instant withdrawn) {
        return new ConsentRecord(UUID.randomUUID(), tenant, applicant, Set.of(ConsentPurpose.CREDIT_APPRAISAL), sources,
                "v1", "en", ConsentRecord.Channel.OTP, "officer", t0, t0.plus(Duration.ofDays(30)), "0".repeat(64), withdrawn);
    }

    ConsentGate.Decision check(ConsentRecord c, Kind k, Instant at) {
        return ConsentGate.check(c, tenant, applicant, k, ConsentPurpose.CREDIT_APPRAISAL, at);
    }

    @Test
    void allowsCoveredCheck() {
        assertThat(check(consent(Set.of(Kind.BUREAU), null), Kind.BUREAU, t0.plusSeconds(60))).isInstanceOf(ConsentGate.Decision.Allowed.class);
    }

    @Test
    void deniesEachFailureMode() {
        var c = consent(Set.of(Kind.BUREAU), null);
        assertThat(check(null, Kind.BUREAU, t0)).isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.NO_CONSENT));
        assertThat(check(c, Kind.KYC, t0.plusSeconds(1))).isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.SOURCE_NOT_COVERED));
        assertThat(check(c, Kind.BUREAU, t0.plus(Duration.ofDays(30)))).isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.EXPIRED));
        assertThat(check(c, Kind.BUREAU, t0.minusSeconds(1))).isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.NOT_YET_VALID));
        assertThat(ConsentGate.check(c, new TenantId(UUID.randomUUID()), applicant, Kind.BUREAU, ConsentPurpose.CREDIT_APPRAISAL, t0.plusSeconds(1)))
                .isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.WRONG_TENANT));
        assertThat(ConsentGate.check(c, tenant, UUID.randomUUID(), Kind.BUREAU, ConsentPurpose.CREDIT_APPRAISAL, t0.plusSeconds(1)))
                .isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.WRONG_APPLICANT));
        assertThat(ConsentGate.check(c, tenant, applicant, Kind.BUREAU, ConsentPurpose.INCOME_VERIFICATION, t0.plusSeconds(1)))
                .isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.PURPOSE_NOT_COVERED));
    }

    @Test
    void withdrawnConsentDenied() {
        var c = consent(Set.of(Kind.BUREAU), t0.plusSeconds(10));
        assertThat(check(c, Kind.BUREAU, t0.plusSeconds(5))).isInstanceOf(ConsentGate.Decision.Allowed.class);
        assertThat(check(c, Kind.BUREAU, t0.plusSeconds(10))).isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.WITHDRAWN));
    }

    @Test
    void anyPicksAValidConsent() {
        var old = consent(Set.of(Kind.KYC), null);
        var good = consent(Set.of(Kind.BUREAU), null);
        assertThat(ConsentGate.checkAny(List.of(old, good), tenant, applicant, Kind.BUREAU, ConsentPurpose.CREDIT_APPRAISAL, t0.plusSeconds(1)))
                .isEqualTo(new ConsentGate.Decision.Allowed(good));
        assertThat(ConsentGate.checkAny(List.of(), tenant, applicant, Kind.BUREAU, ConsentPurpose.CREDIT_APPRAISAL, t0))
                .isEqualTo(new ConsentGate.Decision.Denied(ConsentGate.Reason.NO_CONSENT));
    }
}
