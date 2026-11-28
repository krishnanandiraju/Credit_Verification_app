package com.cvp.core.crypto;

import javax.crypto.SecretKey;

/** A tenant data-encryption key (DEK) and its version. */
public record DataKey(int version, SecretKey key) {
    @Override
    public String toString() {
        return "DataKey[v" + version + ", redacted]";
    }
}
