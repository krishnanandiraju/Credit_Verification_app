package com.cvp.core.adapter;

import java.net.URI;
import java.util.Objects;

/**
 * Where a provider environment lives. Set by platform operators, never by a bank user, so a tenant
 * cannot point the server at an arbitrary host. {@code simulated} marks our own provider simulator.
 */
public record ProviderEndpoint(URI baseUrl, boolean simulated) {
    public ProviderEndpoint {
        Objects.requireNonNull(baseUrl, "baseUrl");
        if (baseUrl.getHost() == null) throw new IllegalArgumentException("endpoint needs a host");
        if (!"https".equals(baseUrl.getScheme()) && !(simulated && "http".equals(baseUrl.getScheme()))) {
            throw new IllegalArgumentException("a real provider endpoint must use https");
        }
    }

    public URI resolve(String path) {
        String b = baseUrl.toString();
        return URI.create((b.endsWith("/") ? b.substring(0, b.length() - 1) : b) + path);
    }
}
