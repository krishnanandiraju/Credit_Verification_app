package com.cvp.app.config;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Provider addresses, set by platform operators. {@code simulatorUrl} replaces every provider's SANDBOX
 * with our simulator; it is for demos and tests and the prod profile refuses to start with it.
 */
@ConfigurationProperties("cvp.providers")
public record ProviderProperties(URI simulatorUrl, Protean protean, Setu setu) {
    public record Protean(URI uat, URI production) {}

    public record Setu(URI sandbox, URI production, URI login) {}
}
