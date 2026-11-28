package com.cvp.adapters.bureau.cibil;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialField;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.port.BureauAdapter;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.List;
import java.util.Set;

/**
 * TransUnion CIBIL adapter. [VENDOR] BLOCKED: TransUnion CIBIL does not publish its member API
 * specification; it comes with the member onboarding kit through the bank's CIBIL relationship.
 *
 * <p>This class deliberately does NOT invent a wire format. Until the kit arrives it declares a
 * provisional credential schema (marked unverified) and fails every call with NOT_CONFIGURED, so it
 * can be registered, configured and tested for gating without ever sending a request.
 */
public final class CibilBureauAdapter implements BureauAdapter {

    @Override
    public ProviderId provider() {
        return ProviderId.BUREAU_CIBIL;
    }

    @Override
    public Set<DeploymentEnvironment> supportedEnvironments() {
        return Set.of(DeploymentEnvironment.UAT, DeploymentEnvironment.PRODUCTION);
    }

    @Override
    public CredentialSchema credentialSchema() {
        // [GUESS] Typical member-integration fields. Replace from the onboarding kit.
        return new CredentialSchema(List.of(
                new CredentialField("memberId", "Member ID", CredentialField.Type.TEXT, true),
                new CredentialField("userId", "User ID", CredentialField.Type.TEXT, true),
                new CredentialField("password", "Password", CredentialField.Type.SECRET, true),
                new CredentialField("clientCertificate", "Client certificate (if issued)", CredentialField.Type.CERTIFICATE_FILE, false),
                new CredentialField("clientPrivateKey", "Client private key (if issued)", CredentialField.Type.PRIVATE_KEY_FILE, false)),
                false, "Provisional guess; not from a CIBIL document");
    }

    @Override
    public ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials) {
        return ConnectionTestResult.failed("CIBIL adapter not implemented: awaiting member onboarding kit");
    }

    @Override
    public AdapterResult<BureauReport> execute(TenantContext tenant, ResolvedCredentials credentials, BureauRequest request, IdempotencyKey key) {
        return new AdapterResult.Failure<>(ErrorClass.NOT_CONFIGURED, "CVP-NOT-IMPLEMENTED",
                "CIBIL integration awaiting member onboarding kit", RawPayload.empty());
    }
}
