package com.cvp.core.adapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Declared by each adapter; drives the credentials form. {@code verified=false} means the field list
 * is our best guess and must be replaced from the vendor onboarding kit.
 */
public record CredentialSchema(List<CredentialField> fields, boolean verified, String sourceNote) {
    static final int MAX_VALUE_LENGTH = 16_384;

    public CredentialSchema {
        fields = List.copyOf(fields);
    }

    /** Checks entered values against this schema. Messages name fields only, never values. */
    public List<String> problems(Map<String, String> values) {
        List<String> out = new ArrayList<>();
        Set<String> known = fields.stream().map(CredentialField::key).collect(Collectors.toSet());
        for (String k : values.keySet()) if (!known.contains(k)) out.add("unknown field");
        for (CredentialField f : fields) {
            String v = values.get(f.key());
            if (f.required() && (v == null || v.isBlank())) out.add(f.label() + " is required");
            if (v != null && v.length() > MAX_VALUE_LENGTH) out.add(f.label() + " is too long");
        }
        return out;
    }

    public static CredentialSchema none() {
        return new CredentialSchema(List.of(), true, "no credentials (synthetic provider)");
    }
}
