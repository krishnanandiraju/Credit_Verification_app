package com.cvp.core.adapter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Decrypted credentials for one call. Created by the vault just before the call and wiped in
 * {@link #close()}. Never log, serialise or store.
 */
public final class ResolvedCredentials implements AutoCloseable {
    private final Map<String, byte[]> values;
    private boolean closed;

    public ResolvedCredentials(Map<String, byte[]> values) {
        this.values = new HashMap<>();
        values.forEach((k, v) -> this.values.put(k, v.clone()));
    }

    public static ResolvedCredentials empty() {
        return new ResolvedCredentials(Map.of());
    }

    public Optional<char[]> get(String key) {
        if (closed) throw new IllegalStateException("credentials already wiped");
        byte[] v = values.get(key);
        return v == null ? Optional.empty() : Optional.of(new String(v, StandardCharsets.UTF_8).toCharArray());
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    @Override
    public void close() {
        values.values().forEach(v -> Arrays.fill(v, (byte) 0));
        values.clear();
        closed = true;
    }

    @Override
    public String toString() {
        return "ResolvedCredentials[redacted]";
    }
}
