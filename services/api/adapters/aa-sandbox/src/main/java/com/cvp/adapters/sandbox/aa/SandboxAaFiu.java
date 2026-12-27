package com.cvp.adapters.sandbox.aa;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.AaConsentRequest;
import com.cvp.core.port.AaResult;
import com.cvp.core.port.AccountAggregatorFiu;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/** SYNTHETIC. VUA starting "pending" returns Pending, then succeeds on the first poll; otherwise one fixed statement. */
public final class SandboxAaFiu implements AccountAggregatorFiu {

    @Override
    public ProviderId provider() {
        return ProviderId.AA_SANDBOX;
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
        return ConnectionTestResult.ok("sandbox AA reachable (synthetic)");
    }

    @Override
    public AdapterResult<AaResult> execute(TenantContext tenant, ResolvedCredentials credentials, AaConsentRequest req, IdempotencyKey key) {
        String handle = "SBX-CH-" + Integer.toHexString(key.value().hashCode());
        if (req.customerVua().startsWith("pending")) {
            return new AdapterResult.Pending<>(new VendorRef(handle), Duration.ofMinutes(5));
        }
        return approved(handle);
    }

    @Override
    public AdapterResult<AaResult> poll(TenantContext tenant, ResolvedCredentials credentials, VendorRef ref, AaConsentRequest req) {
        return approved(ref.value());
    }

    private static AdapterResult<AaResult> approved(String handle) {
        AaResult r = new AaResult(handle, "ACTIVE", List.of(new AaResult.Statement("SBX-FIP", "XXXXXX1234", "SAVINGS",
                BigDecimal.valueOf(55_000), 1, BigDecimal.valueOf(12_500))));
        return new AdapterResult.Success<>(r, RawPayload.json("{\"synthetic\":true}"), new VendorRef(handle));
    }
}
