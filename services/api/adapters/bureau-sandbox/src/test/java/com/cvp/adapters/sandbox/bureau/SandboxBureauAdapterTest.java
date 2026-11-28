package com.cvp.adapters.sandbox.bureau;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SandboxBureauAdapterTest {
    final SandboxBureauAdapter a = new SandboxBureauAdapter();
    final TenantContext t = new TenantContext(new TenantId(UUID.randomUUID()), "u", DeploymentEnvironment.SANDBOX);

    AdapterResult<BureauReport> run(String pan) {
        return a.execute(t, ResolvedCredentials.empty(), new BureauRequest("Test", LocalDate.of(1990, 1, 1), "M", pan, null,
                List.of(), "NEW_LOAN", null, null, BureauRequest.EnquiryType.HARD), new IdempotencyKey("k1"));
    }

    @Test
    void deterministicScoreInRange() {
        var r1 = (AdapterResult.Success<BureauReport>) run("ABCDE1234F");
        var r2 = (AdapterResult.Success<BureauReport>) run("ABCDE1234F");
        assertThat(r1.normalised().score()).isBetween(300, 900).isEqualTo(r2.normalised().score());
        assertThat(r1.normalised().accounts()).isNotEmpty().allSatisfy(acc -> assertThat(acc.dpd36()).hasSize(36));
    }

    @Test
    void fixtures() {
        assertThat(((AdapterResult.Failure<?>) run("ABCDE0000F")).cls()).isEqualTo(ErrorClass.NO_RECORD);
        assertThat(((AdapterResult.Failure<?>) run("ABCDE9999F")).cls()).isEqualTo(ErrorClass.VENDOR_DOWN);
        assertThat(((AdapterResult.Failure<?>) run("ABCDE8888F")).cls()).isEqualTo(ErrorClass.AUTH);
        assertThat(((AdapterResult.Success<BureauReport>) run("ABCDE1111F")).normalised().thinFile()).isTrue();
        assertThat(((AdapterResult.Success<BureauReport>) run("ABCDE2222F")).normalised().alerts()).contains("SUIT_FILED");
    }

    @Test
    void sandboxOnly() {
        assertThat(a.supportedEnvironments()).containsExactly(DeploymentEnvironment.SANDBOX);
        assertThat(a.provider().synthetic()).isTrue();
    }
}
