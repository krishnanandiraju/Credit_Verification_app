package com.cvp.app.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * One entry per bank realm. The JWKS URI is configured explicitly (no discovery at startup), so the
 * API can reach Keycloak on an internal address while tokens carry the public issuer.
 */
@ConfigurationProperties("cvp.security")
public record SecurityProperties(String audience, List<Realm> realms) {
    public record Realm(String issuer, String jwkSetUri) {}

    public SecurityProperties {
        audience = audience == null ? "cvp-api" : audience;
        realms = realms == null ? List.of() : List.copyOf(realms);
    }
}
