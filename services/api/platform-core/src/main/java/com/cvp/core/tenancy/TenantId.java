package com.cvp.core.tenancy;

import java.util.Objects;
import java.util.UUID;

/** Identifies a bank (tenant). Every row, key and credential is scoped to one. */
public record TenantId(UUID value) {
    public TenantId {
        Objects.requireNonNull(value, "tenant id");
    }

    public static TenantId of(String s) {
        return new TenantId(UUID.fromString(s));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
