package com.cvp.app.providers;

import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantId;

/**
 * The only component that can decrypt provider credentials. Write-only from the UI: secrets go in,
 * only fingerprints come out.
 */
public interface CredentialVault {
    ResolvedCredentials resolve(TenantId tenant, ProviderId provider, DeploymentEnvironment env, String credentialRef);
}
