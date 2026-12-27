package com.cvp.adapters.kyc.protean;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderEndpoint;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorHttp;
import com.cvp.core.port.KycRequest;
import com.cvp.core.port.KycResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import com.cvp.tools.simulator.DemoCertificate;
import com.cvp.tools.simulator.ProviderSimulator;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ProteanPanAdapterTest {
    static final TenantContext BANK = new TenantContext(new TenantId(UUID.randomUUID()), "admin1", DeploymentEnvironment.SANDBOX);
    static ProviderSimulator sim;
    static DemoCertificate registered;
    static DemoCertificate other;

    @BeforeAll
    static void start() throws Exception {
        registered = DemoCertificate.create(30);
        other = DemoCertificate.create(30);
        sim = new ProviderSimulator(0, null);
        sim.registerProteanCertificate(registered.certificatePem());
    }

    @AfterAll
    static void stop() {
        sim.close();
    }

    static ProteanPanAdapter adapter(String url, Clock clock) {
        return new ProteanPanAdapter(Map.of(DeploymentEnvironment.SANDBOX, new ProviderEndpoint(URI.create(url), true)), new VendorHttp(), clock);
    }

    static ResolvedCredentials creds(String user, String key, String cert) {
        return new ResolvedCredentials(Map.of("userId", b(user), "signingKey", b(key), "signingCertificate", b(cert)), DeploymentEnvironment.SANDBOX);
    }

    static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static ResolvedCredentials good() {
        return creds("DEMOBANK", registered.keyPem(), registered.certificatePem());
    }

    static AdapterResult<KycResult> check(ResolvedCredentials c, String pan) {
        return adapter(sim.url(), Clock.systemUTC()).execute(BANK, c,
                new KycRequest(KycRequest.DocType.PAN, pan, "Synthetic Applicant", LocalDate.of(1990, 1, 31)), new IdempotencyKey("k"));
    }

    static KycResult ok(String pan) {
        return ((AdapterResult.Success<KycResult>) check(good(), pan)).normalised();
    }

    static AdapterResult.Failure<KycResult> failed(AdapterResult<KycResult> r) {
        assertThat(r).isInstanceOf(AdapterResult.Failure.class);
        return (AdapterResult.Failure<KycResult>) r;
    }

    @Test
    void mapsDocumentedPanStatuses() {
        assertThat(ok("ABCDE1234F")).isEqualTo(new KycResult(true, 100, "OPERATIVE", true, true, null));
        assertThat(ok("ABCDE5555F")).isEqualTo(new KycResult(true, 100, "INOPERATIVE", false, true, null));
        assertThat(ok("ABCDE6666F").nameMatchScore()).isZero();
        assertThat(ok("ABCDE7777F").event()).isEqualTo("DEATH");
        assertThat(ok("ABCDE0000F")).isEqualTo(new KycResult(false, 0, "NOT_FOUND", null));
    }

    @Test
    void connectionTestAcceptsGoodAndNamesTheProblemOtherwise() {
        ProteanPanAdapter a = adapter(sim.url(), Clock.systemUTC());
        assertThat(a.testConnection(BANK, good()).ok()).isTrue();
        assertThat(a.testConnection(BANK, creds("WRONGONE", registered.keyPem(), registered.certificatePem())).safeMessage()).contains("could not authenticate");
        assertThat(a.testConnection(BANK, creds("DEMOBANK", other.keyPem(), other.certificatePem())).safeMessage()).contains("not the one registered");
        assertThat(a.testConnection(BANK, creds("DEMOBANK", other.keyPem(), registered.certificatePem())).safeMessage()).contains("does not belong");
        assertThat(a.testConnection(BANK, creds("DEMOBANK", "not a key", registered.certificatePem())).safeMessage()).contains("cannot read");
    }

    @Test
    void expiredCertificateIsCaughtBeforeCalling() {
        Clock later = Clock.offset(Clock.systemUTC(), Duration.ofDays(60));
        assertThat(adapter("http://localhost:1", later).testConnection(BANK, good()).safeMessage()).contains("expired");
    }

    @Test
    void unreachableProviderIsSafeToRetry() {
        var r = adapter("http://localhost:1", Clock.systemUTC()).execute(BANK, good(),
                new KycRequest(KycRequest.DocType.PAN, "ABCDE1234F", "A B", LocalDate.of(1990, 1, 31)), new IdempotencyKey("k"));
        assertThat(failed(r).cls()).isEqualTo(ErrorClass.RETRYABLE);
    }

    @Test
    void missingInputNeverReachesTheProvider() {
        assertThat(failed(check(good(), "BAD")).cls()).isEqualTo(ErrorClass.INVALID_INPUT);
        var noDob = adapter("http://localhost:1", Clock.systemUTC()).execute(BANK, good(),
                new KycRequest(KycRequest.DocType.PAN, "ABCDE1234F", "A B", null), new IdempotencyKey("k"));
        assertThat(failed(noDob).cls()).isEqualTo(ErrorClass.INVALID_INPUT);
    }
}
