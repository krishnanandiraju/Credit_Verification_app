package com.cvp.core.adapter;

import java.util.Objects;

/** One key per check attempt. A bureau enquiry is sent at most once per key. */
public record IdempotencyKey(String value) {
    public IdempotencyKey {
        Objects.requireNonNull(value, "idempotency key");
        if (value.isBlank() || value.length() > 128) {
            throw new IllegalArgumentException("idempotency key must be 1-128 chars");
        }
    }
}
