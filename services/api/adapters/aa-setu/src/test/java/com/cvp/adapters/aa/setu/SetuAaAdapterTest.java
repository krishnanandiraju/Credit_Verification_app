package com.cvp.adapters.aa.setu;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderEndpoint;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorHttp;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.AaConsentRequest;
import com.cvp.core.port.AaResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import com.cvp.tools.simulator.ProviderSimulator;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SetuAaAdapterTest {
    static final TenantContext BANK = new TenantContext(new TenantId(UUID.randomUUID()), "officer1", DeploymentEnvironment.SANDBOX);
    static ProviderSimulator sim;
    static SetuAaAdapter adapter;

    @BeforeAll
    static void start() throws Exception {
        sim = new ProviderSimulator(0, null);
        ProviderEndpoint e = new ProviderEndpoint(URI.create(sim.url()), true);
        adapter = new SetuAaAdapter(Map.of(DeploymentEnvironment.SANDBOX, new SetuAaAdapter.Endpoints(e,
                new ProviderEndpoint(e.resolve("/setu/login"), true))), new VendorHttp());
    }

    @AfterAll
    static void stop() {
        sim.close();
    }

    static ResolvedCredentials creds(String id, String secret, String product) {
        return new ResolvedCredentials(Map.of("clientId", b(id), "clientSecret", b(secret), "productInstanceId", b(product)), DeploymentEnvironment.SANDBOX);
    }

    static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static ResolvedCredentials good() {
        return creds("demo-client", "demo-secret", "demo-product");
    }

    static AaConsentRequest request(String mobile) {
        LocalDate to = LocalDate.now();
        return new AaConsentRequest(mobile, List.of("DEPOSIT"), to.minusMonths(12), to, "105", "ONETIME");
    }

    static AdapterResult.Pending<AaResult> pending(AdapterResult<AaResult> r) {
        assertThat(r).isInstanceOf(AdapterResult.Pending.class);
        return (AdapterResult.Pending<AaResult>) r;
    }

    @Test
    void consentThenApprovalThenData() {
        AaConsentRequest req = request("9876543210");
        var started = pending(adapter.execute(BANK, good(), req, new IdempotencyKey("k")));
        assertThat(started.actionUrl()).startsWith(sim.url() + "/v2/consents/webview/");
        assertThat(pending(adapter.poll(BANK, good(), started.ref(), req)).ref()).isEqualTo(started.ref());

        sim.setConsent(started.ref().value().substring(2), "ACTIVE");
        var session = pending(adapter.poll(BANK, good(), started.ref(), req));
        assertThat(session.ref().value()).startsWith("S:");
        var done = (AdapterResult.Success<AaResult>) adapter.poll(BANK, good(), session.ref(), req);
        AaResult.Statement s = done.normalised().statements().getFirst();
        assertThat(s.maskedAccount()).isEqualTo("XXXX4321");
        assertThat(s.avgMonthlyCredit()).isEqualByComparingTo("55000");
        assertThat(s.monthlyEmiOutflow()).isEqualByComparingTo("12500");
        assertThat(s.bounceCount()).isEqualTo(1);
    }

    @Test
    void refusalIsAConsentFailure() {
        AaConsentRequest req = request("9876500001");
        var started = pending(adapter.execute(BANK, good(), req, new IdempotencyKey("k")));
        var r = (AdapterResult.Failure<AaResult>) adapter.poll(BANK, good(), started.ref(), req);
        assertThat(r.cls()).isEqualTo(ErrorClass.CONSENT);
    }

    @Test
    void connectionTestChecksLoginAndProduct() {
        assertThat(adapter.testConnection(BANK, good()).ok()).isTrue();
        assertThat(adapter.testConnection(BANK, creds("demo-client", "wrong", "demo-product")).safeMessage()).contains("client ID or secret");
        assertThat(adapter.testConnection(BANK, creds("demo-client", "demo-secret", "other")).safeMessage()).contains("product instance ID");
    }

    @Test
    void tamperedReferenceIsRefused() {
        var r = (AdapterResult.Failure<AaResult>) adapter.poll(BANK, good(), new VendorRef("C:../../sessions"), request("9876543210"));
        assertThat(r.vendorCode()).isEqualTo("CVP-BAD-REF");
    }

    @Test
    void missingTransactionListIsUnknownNotZero() throws Exception {
        var fips = new ObjectMapper().readTree("[{\"fipID\":\"F\",\"accounts\":[{\"maskedAccNumber\":\"XX12\",\"data\":{\"account\":{\"type\":\"deposit\"}}}]}]");
        var s = StatementReader.read(fips, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 1)).getFirst();
        assertThat(s.avgMonthlyCredit()).isNull();
        assertThat(s.monthlyEmiOutflow()).isNull();
    }
}
