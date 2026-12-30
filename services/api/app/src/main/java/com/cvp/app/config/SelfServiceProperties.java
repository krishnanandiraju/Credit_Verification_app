package com.cvp.app.config;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Sign-in settings for the borrower page. No issuer = the page says it is not available. */
@ConfigurationProperties("cvp.self-service")
public record SelfServiceProperties(String issuer, String clientId) {
    public SelfServiceProperties {
        issuer = issuer == null || issuer.isBlank() ? null : issuer;
        clientId = clientId == null || clientId.isBlank() ? "cvp-borrower" : clientId;
    }

    /** scheme://host[:port], for the page's Content-Security-Policy. */
    public String issuerOrigin() {
        URI u = URI.create(issuer);
        return u.getScheme() + "://" + u.getRawAuthority();
    }
}
