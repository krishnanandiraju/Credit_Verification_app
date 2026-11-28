package com.cvp.app.providers;

import com.cvp.app.web.BusinessRuleException;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantId;
import org.springframework.stereotype.Component;

/**
 * [TODO prod] Placeholder until a secret store is chosen (cloud on hold). Gives empty credentials
 * to synthetic providers and refuses every real provider, so nothing real can be called by accident.
 */
@Component
public class SyntheticOnlyCredentialVault implements CredentialVault {
    @Override
    public ResolvedCredentials resolve(TenantId tenant, ProviderId provider, DeploymentEnvironment env, String ref) {
        if (provider.synthetic()) return ResolvedCredentials.empty();
        throw new BusinessRuleException("CREDENTIALS_UNAVAILABLE", "no secret store configured for " + provider);
    }
}
