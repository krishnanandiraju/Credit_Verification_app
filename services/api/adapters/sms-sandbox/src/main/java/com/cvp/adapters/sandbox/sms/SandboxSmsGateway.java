package com.cvp.adapters.sandbox.sms;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.SmsGateway;
import com.cvp.core.port.SmsRequest;
import com.cvp.core.port.SmsResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Set;

/** SYNTHETIC. Sends nothing. Rejects requests without a DLT template id, like a real DLT gateway. */
public final class SandboxSmsGateway implements SmsGateway {

    @Override
    public ProviderId provider() {
        return ProviderId.SMS_SANDBOX;
    }

    @Override
    public Set<DeploymentEnvironment> supportedEnvironments() {
        return Set.of(DeploymentEnvironment.SANDBOX);
    }

    @Override
    public CredentialSchema credentialSchema() {
        return CredentialSchema.none();
    }

    @Override
    public ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials) {
        return ConnectionTestResult.ok("sandbox SMS reachable (synthetic)");
    }

    @Override
    public AdapterResult<SmsResult> execute(TenantContext tenant, ResolvedCredentials credentials, SmsRequest req, IdempotencyKey key) {
        if (req.dltTemplateId() == null || req.dltTemplateId().isBlank()) {
            return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "SBX-DLT", "DLT template id required", RawPayload.empty());
        }
        return new AdapterResult.Success<>(new SmsResult("SBX-MSG-" + key.value(), "DELIVERED"), RawPayload.empty(), new VendorRef(key.value()));
    }
}
