package com.cvp.core.adapter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Raw vendor response bytes. The executor encrypts and stores it and records its SHA-256 in the
 * audit log; adapters must not persist it themselves.
 */
public record RawPayload(String contentType, byte[] bytes) {
    public RawPayload {
        bytes = bytes == null ? new byte[0] : bytes.clone();
    }

    public static RawPayload json(String json) {
        return new RawPayload("application/json", json.getBytes(StandardCharsets.UTF_8));
    }

    public static RawPayload empty() {
        return new RawPayload("application/octet-stream", new byte[0]);
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RawPayload r && r.contentType.equals(contentType) && Arrays.equals(r.bytes, bytes);
    }

    @Override
    public int hashCode() {
        return 31 * contentType.hashCode() + Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "RawPayload[" + contentType + ", " + bytes.length + " bytes]";
    }
}
