package com.cvp.adapters.bureau.cibil;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The CIBIL adapter is a stub: it must fail closed, never return a made-up report. */
class CibilBureauAdapterTest {
    final CibilBureauAdapter a = new CibilBureauAdapter();
    final TenantContext t = new TenantContext(new TenantId(UUID.randomUUID()), "u", DeploymentEnvironment.UAT);

    @Test
    void everyCallFailsNotConfigured() {
        var r = a.execute(t, ResolvedCredentials.empty(), new BureauRequest("Test", LocalDate.of(1990, 1, 1), "M", "ABCDE1234F", null,
                List.of(), "NEW_LOAN", null, null, BureauRequest.EnquiryType.HARD), new IdempotencyKey("k"));
        assertThat(((AdapterResult.Failure<?>) r).cls()).isEqualTo(ErrorClass.NOT_CONFIGURED);
        assertThat(a.provider().synthetic()).isFalse();
        assertThat(a.supportedEnvironments()).doesNotContain(DeploymentEnvironment.SANDBOX);
    }
}
