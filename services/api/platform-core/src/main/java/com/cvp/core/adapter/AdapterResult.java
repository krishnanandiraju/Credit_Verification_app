package com.cvp.core.adapter;

import java.time.Duration;

public sealed interface AdapterResult<T> {

    record Success<T>(T normalised, RawPayload raw, VendorRef ref) implements AdapterResult<T> {}

    /** Async vendors (AA): poll or wait for webhook. */
    record Pending<T>(VendorRef ref, Duration pollAfter, String actionUrl) implements AdapterResult<T> {
        /** actionUrl: page the applicant must open to continue (AA consent approval), or null. */
        public Pending(VendorRef ref, Duration pollAfter) {
            this(ref, pollAfter, null);
        }
    }

    /** safeMessage must contain no PII; it is shown to bank staff and logged. */
    record Failure<T>(ErrorClass cls, String vendorCode, String safeMessage, RawPayload raw)
            implements AdapterResult<T> {}
}
