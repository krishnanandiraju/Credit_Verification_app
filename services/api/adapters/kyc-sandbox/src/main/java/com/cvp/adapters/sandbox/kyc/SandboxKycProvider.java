package com.cvp.adapters.sandbox.kyc;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.KycProvider;
import com.cvp.core.port.KycRequest;
import com.cvp.core.port.KycResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * SYNTHETIC. PAN format is validated for real; outcome by suffix: {@code ...0000F} invalid,
 * {@code ...5555F} inoperative (not Aadhaar-seeded), otherwise valid/operative. Name match is
 * 100 unless the name contains "MISMATCH".
 */
public final class SandboxKycProvider implements KycProvider {
    private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");

    @Override
    public ProviderId provider() {
        return ProviderId.KYC_SANDBOX;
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
        return ConnectionTestResult.ok("sandbox KYC reachable (synthetic)");
    }

    @Override
    public AdapterResult<KycResult> execute(TenantContext tenant, ResolvedCredentials credentials, KycRequest req, IdempotencyKey key) {
        String num = req.docNumber() == null ? "" : req.docNumber().strip().toUpperCase();
        if (req.docType() == KycRequest.DocType.PAN && !PAN.matcher(num).matches()) {
            return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "SBX-FORMAT", "PAN format invalid", RawPayload.empty());
        }
        VendorRef ref = new VendorRef("SBX-KYC-" + key.value().hashCode());
        if (num.endsWith("0000F")) {
            return new AdapterResult.Success<>(new KycResult(false, 0, "INVALID", null), RawPayload.json("{\"synthetic\":true}"), ref);
        }
        int match = req.nameToMatch() != null && req.nameToMatch().toUpperCase().contains("MISMATCH") ? 35 : 100;
        boolean inoperative = num.endsWith("5555F");
        KycResult r = new KycResult(true, match, inoperative ? "INOPERATIVE" : "OPERATIVE", !inoperative);
        return new AdapterResult.Success<>(r, RawPayload.json("{\"synthetic\":true}"), ref);
    }
}
