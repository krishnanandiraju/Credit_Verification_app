package com.cvp.core.adapter;

import java.util.List;

/**
 * Declared by each adapter; drives the credentials form. {@code verified=false} means the field list
 * is our best guess and must be replaced from the vendor onboarding kit.
 */
public record CredentialSchema(List<CredentialField> fields, boolean verified, String sourceNote) {
    public CredentialSchema {
        fields = List.copyOf(fields);
    }

    public static CredentialSchema none() {
        return new CredentialSchema(List.of(), true, "no credentials (synthetic provider)");
    }
}
