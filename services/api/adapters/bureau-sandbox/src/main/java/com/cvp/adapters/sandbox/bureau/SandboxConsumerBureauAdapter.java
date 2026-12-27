package com.cvp.adapters.sandbox.bureau;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.port.ConsumerBureauAdapter;
import com.cvp.core.port.ConsumerReportRequest;
import com.cvp.core.port.ConsumerReportResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** SYNTHETIC. Sends no OTP; the accepted one is always 123456. Reports use {@link SandboxBureauAdapter}'s fixtures. */
public final class SandboxConsumerBureauAdapter implements ConsumerBureauAdapter {
    private static final char[] OTP = "123456".toCharArray();
    private final SandboxBureauAdapter reports = new SandboxBureauAdapter();

    @Override
    public ProviderId provider() {
        return ProviderId.CONSUMER_BUREAU_SANDBOX;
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
        return ConnectionTestResult.ok("sandbox consumer bureau reachable (synthetic)");
    }

    @Override
    public AdapterResult<ConsumerReportResult> execute(TenantContext tenant, ResolvedCredentials credentials,
                                                       ConsumerReportRequest req, IdempotencyKey key) {
        if (req.step() == ConsumerReportRequest.Step.START) {
            String ref = "SBX-OTP-" + key.value();
            return new AdapterResult.Success<>(ConsumerReportResult.otpSent(ref), RawPayload.empty(), new VendorRef(ref));
        }
        if (req.challengeRef() == null || !Arrays.equals(OTP, req.otp())) {
            return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "SBX-OTP", "the OTP is not correct", RawPayload.empty());
        }
        var enquiry = new BureauRequest(req.fullName(), req.dateOfBirth(), null, req.pan(), req.mobile(), List.of(),
                "SELF", null, null, BureauRequest.EnquiryType.SOFT);
        return switch (reports.execute(tenant, credentials, enquiry, key)) {
            case AdapterResult.Success<BureauReport> s ->
                    new AdapterResult.Success<>(ConsumerReportResult.of(s.normalised()), s.raw(), s.ref());
            case AdapterResult.Pending<BureauReport> p -> new AdapterResult.Pending<>(p.ref(), p.pollAfter());
            case AdapterResult.Failure<BureauReport> f ->
                    new AdapterResult.Failure<>(f.cls(), f.vendorCode(), f.safeMessage(), f.raw());
        };
    }
}
