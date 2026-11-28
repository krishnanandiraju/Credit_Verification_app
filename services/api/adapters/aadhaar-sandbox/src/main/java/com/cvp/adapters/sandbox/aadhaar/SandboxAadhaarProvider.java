package com.cvp.adapters.sandbox.aadhaar;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.pii.Verhoeff;
import com.cvp.core.port.AadhaarProvider;
import com.cvp.core.port.AadhaarRequest;
import com.cvp.core.port.AadhaarResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Set;
import java.util.UUID;

/**
 * SYNTHETIC stand-in for the bank's AUA/KUA. Verhoeff check is real. OTP "123456" verifies, anything
 * else fails. Returns only the masked number and a reference, never the full number.
 */
public final class SandboxAadhaarProvider implements AadhaarProvider {

    @Override
    public ProviderId provider() {
        return ProviderId.AADHAAR_SANDBOX;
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
        return ConnectionTestResult.ok("sandbox AUA reachable (synthetic)");
    }

    @Override
    public AdapterResult<AadhaarResult> execute(TenantContext tenant, ResolvedCredentials credentials, AadhaarRequest req, IdempotencyKey key) {
        if (!Verhoeff.isValidAadhaar(req.aadhaarNumber())) {
            return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "SBX-998", "Aadhaar number failed checksum", RawPayload.empty());
        }
        String masked = "XXXX-XXXX-" + new String(req.aadhaarNumber(), 8, 4);
        String ref = "SBX-AUA-" + UUID.nameUUIDFromBytes(key.value().getBytes());
        return switch (req.authType()) {
            case OTP_REQUEST -> new AdapterResult.Success<>(
                    new AadhaarResult(false, masked, ref, "OTP_SENT", "SBX-TXN-" + key.value().hashCode(), null, null, null),
                    RawPayload.json("{\"synthetic\":true}"), new VendorRef(ref));
            case OTP_VERIFY -> "123456".equals(req.otp() == null ? null : new String(req.otp()))
                    ? new AdapterResult.Success<>(new AadhaarResult(true, masked, ref, "000", req.otpTxnId(), "SYNTHETIC APPLICANT", "1990-01-01", "M"),
                            RawPayload.json("{\"synthetic\":true}"), new VendorRef(ref))
                    : new AdapterResult.Failure<>(ErrorClass.RETRYABLE, "SBX-400", "OTP did not match", RawPayload.empty());
            default -> new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "SBX-UNSUPPORTED", "auth type not in sandbox", RawPayload.empty());
        };
    }
}
