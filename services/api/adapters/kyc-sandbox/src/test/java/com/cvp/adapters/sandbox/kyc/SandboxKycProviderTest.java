package com.cvp.adapters.sandbox.kyc;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.port.KycRequest;
import com.cvp.core.port.KycResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SandboxKycProviderTest {
    final SandboxKycProvider p = new SandboxKycProvider();
    final TenantContext t = new TenantContext(new TenantId(UUID.randomUUID()), "u", DeploymentEnvironment.SANDBOX);

    AdapterResult<KycResult> run(String pan, String name) {
        return p.execute(t, ResolvedCredentials.empty(), new KycRequest(KycRequest.DocType.PAN, pan, name, LocalDate.of(1990, 1, 1)), new IdempotencyKey("k"));
    }

    static KycResult ok(AdapterResult<KycResult> r) {
        return ((AdapterResult.Success<KycResult>) r).normalised();
    }

    @Test
    void panFixtures() {
        assertThat(ok(run("ABCDE1234F", "Test"))).isEqualTo(new KycResult(true, 100, "OPERATIVE", true));
        assertThat(ok(run("ABCDE5555F", "Test")).status()).isEqualTo("INOPERATIVE");
        assertThat(ok(run("ABCDE0000F", "Test")).valid()).isFalse();
        assertThat(ok(run("ABCDE1234F", "Name Mismatch")).nameMatchScore()).isEqualTo(35);
    }

    @Test
    void malformedPanRefused() {
        assertThat(((AdapterResult.Failure<?>) run("12345", "Test")).cls()).isEqualTo(ErrorClass.INVALID_INPUT);
        assertThat(((AdapterResult.Failure<?>) run(null, "Test")).cls()).isEqualTo(ErrorClass.INVALID_INPUT);
    }

    @Test
    void sandboxOnly() {
        assertThat(p.supportedEnvironments()).containsExactly(DeploymentEnvironment.SANDBOX);
        assertThat(p.provider().synthetic()).isTrue();
    }
}
