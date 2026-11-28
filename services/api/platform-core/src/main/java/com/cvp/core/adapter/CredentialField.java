package com.cvp.core.adapter;

/** One field a bank admin enters on the provider-credentials screen. */
public record CredentialField(String key, String label, Type type, boolean required) {
    public enum Type { TEXT, SECRET, CERTIFICATE_FILE, PRIVATE_KEY_FILE }

    public boolean secret() {
        return type != Type.TEXT;
    }
}
