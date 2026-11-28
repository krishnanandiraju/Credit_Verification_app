package com.cvp.core.adapter;

public enum ErrorClass {
    /** Safe to retry: the vendor did not act on the request. */
    RETRYABLE,
    AUTH,
    INVALID_INPUT,
    NO_RECORD,
    CONSENT,
    /** Vendor unreachable or timed out. The request may or may not have reached the vendor. */
    VENDOR_DOWN,
    /** Adapter is not wired to a real vendor yet (no onboarding kit / credentials). */
    NOT_CONFIGURED,
    FINAL
}
