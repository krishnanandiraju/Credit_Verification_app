package com.cvp.core.adapter;

import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Set;

/**
 * Contract every vendor integration implements. The case engine never calls a vendor SDK directly;
 * it goes through the executor, which enforces consent, credentials, idempotency and audit.
 */
public interface ExternalCheckAdapter<REQ, RES> {
    ProviderId provider();

    Set<DeploymentEnvironment> supportedEnvironments();

    CredentialSchema credentialSchema();

    Class<REQ> requestType();

    ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials);

    AdapterResult<RES> execute(TenantContext tenant, ResolvedCredentials credentials, REQ request, IdempotencyKey key);
}
