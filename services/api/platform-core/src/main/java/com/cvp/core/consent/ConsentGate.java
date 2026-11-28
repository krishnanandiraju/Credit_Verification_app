package com.cvp.core.consent;

import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.TenantId;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side hard gate: no external check runs without a matching, unexpired, non-withdrawn
 * consent of the same tenant and applicant that covers both the data source and the purpose.
 */
public final class ConsentGate {
    private ConsentGate() {}

    public sealed interface Decision {
        record Allowed(ConsentRecord consent) implements Decision {}

        record Denied(Reason reason) implements Decision {}
    }

    public enum Reason { NO_CONSENT, WRONG_TENANT, WRONG_APPLICANT, WITHDRAWN, EXPIRED, NOT_YET_VALID,
        SOURCE_NOT_COVERED, PURPOSE_NOT_COVERED }

    public static Decision check(ConsentRecord c, TenantId tenant, UUID applicant, ProviderId.Kind source,
                                 ConsentPurpose purpose, Instant now) {
        if (c == null) return new Decision.Denied(Reason.NO_CONSENT);
        if (!c.tenantId().equals(tenant)) return new Decision.Denied(Reason.WRONG_TENANT);
        if (!c.applicantId().equals(applicant)) return new Decision.Denied(Reason.WRONG_APPLICANT);
        if (c.withdrawnAt() != null && !c.withdrawnAt().isAfter(now)) return new Decision.Denied(Reason.WITHDRAWN);
        if (now.isBefore(c.capturedAt())) return new Decision.Denied(Reason.NOT_YET_VALID);
        if (!now.isBefore(c.validUntil())) return new Decision.Denied(Reason.EXPIRED);
        if (!c.dataSources().contains(source)) return new Decision.Denied(Reason.SOURCE_NOT_COVERED);
        if (!c.purposes().contains(purpose)) return new Decision.Denied(Reason.PURPOSE_NOT_COVERED);
        return new Decision.Allowed(c);
    }

    /** Picks the most recent consent that allows the check, else the most specific denial. */
    public static Decision checkAny(Collection<ConsentRecord> consents, TenantId tenant, UUID applicant,
                                    ProviderId.Kind source, ConsentPurpose purpose, Instant now) {
        Optional<Decision> allowed = consents.stream()
                .sorted(Comparator.comparing(ConsentRecord::capturedAt).reversed())
                .map(c -> check(c, tenant, applicant, source, purpose, now))
                .filter(d -> d instanceof Decision.Allowed)
                .findFirst();
        if (allowed.isPresent()) return allowed.get();
        return consents.stream()
                .max(Comparator.comparing(ConsentRecord::capturedAt))
                .map(c -> check(c, tenant, applicant, source, purpose, now))
                .orElse(new Decision.Denied(Reason.NO_CONSENT));
    }
}
