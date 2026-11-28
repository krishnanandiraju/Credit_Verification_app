package com.cvp.adapters.sandbox.aadhaar;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.pii.Verhoeff;
import com.cvp.core.port.AadhaarRequest;
import com.cvp.core.port.AadhaarResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SandboxAadhaarProviderTest {
    final SandboxAadhaarProvider p = new SandboxAadhaarProvider();
    final TenantContext t = new TenantContext(new TenantId(UUID.randomUUID()), "u", DeploymentEnvironment.SANDBOX);
    final String num = "23456789012" + Verhoeff.checkDigit("23456789012");

    @Test
    void otpFlowReturnsOnlyMaskedNumber() {
        var r = (AdapterResult.Success<AadhaarResult>) p.execute(t, ResolvedCredentials.empty(),
                new AadhaarRequest(num.toCharArray(), AadhaarRequest.AuthType.OTP_VERIFY, "txn", "123456".toCharArray(), "c1"), new IdempotencyKey("k"));
        assertThat(r.normalised().authenticated()).isTrue();
        assertThat(r.normalised().maskedNumber()).isEqualTo("XXXX-XXXX-" + num.substring(8));
        assertThat(r.normalised().toString()).doesNotContain(num);
    }

    @Test
    void badChecksumAndWrongOtpRejected() {
        String badNum = num.substring(0, 11) + ((num.charAt(11) - '0' + 1) % 10);
        var bad = p.execute(t, ResolvedCredentials.empty(),
                new AadhaarRequest(badNum.toCharArray(), AadhaarRequest.AuthType.OTP_REQUEST, null, null, "c"), new IdempotencyKey("k"));
        assertThat(((AdapterResult.Failure<?>) bad).cls()).isEqualTo(ErrorClass.INVALID_INPUT);
        var wrong = p.execute(t, ResolvedCredentials.empty(),
                new AadhaarRequest(num.toCharArray(), AadhaarRequest.AuthType.OTP_VERIFY, "txn", "000000".toCharArray(), "c1"), new IdempotencyKey("k"));
        assertThat(wrong).isInstanceOf(AdapterResult.Failure.class);
    }
}
