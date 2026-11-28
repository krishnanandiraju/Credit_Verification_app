package com.cvp.core.tenancy;

import java.util.Objects;

/**
 * The verified tenant and actor for the current unit of work. Built from the access token,
 * never from request parameters.
 */
public record TenantContext(TenantId tenantId, String actor, DeploymentEnvironment environment) {
    public TenantContext {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(environment, "environment");
    }
}
