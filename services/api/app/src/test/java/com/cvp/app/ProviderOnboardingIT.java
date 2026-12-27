package com.cvp.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cvp.tools.simulator.DemoCertificate;
import com.cvp.tools.simulator.ProviderSimulator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** A bank enters credentials, tests them, gets a second approval and runs checks, all without code changes. */
@SpringBootTest
@AutoConfigureMockMvc
class ProviderOnboardingIT extends PostgresTestBase {
    static final ProviderSimulator SIM;
    static final DemoCertificate CERT;

    static {
        try {
            CERT = DemoCertificate.create(30);
            SIM = new ProviderSimulator(0, null);
            SIM.registerProteanCertificate(CERT.certificatePem());
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void simulator(DynamicPropertyRegistry r) {
        r.add("cvp.providers.simulator-url", SIM::url);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    UUID bank;

    @BeforeEach
    void newBank() throws Exception {
        bank = tenant("SANDBOX", null);
    }

    static UUID tenant(String environment, String issuer) throws Exception {
        UUID id = UUID.randomUUID();
        try (var c = owner(); var ps = c.prepareStatement(
                "INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer) VALUES (?, ?, 'Bank', 'UCB', ?, ?)")) {
            ps.setObject(1, id);
            ps.setString(2, "B" + id.toString().substring(0, 8));
            ps.setString(3, environment);
            ps.setString(4, issuer);
            ps.executeUpdate();
        }
        return id;
    }

    JsonNode call(MockHttpServletRequestBuilder req, Object body, UUID tenant, String user, String role, int expect) throws Exception {
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body));
        String out = mvc.perform(req.with(jwt().jwt(j -> j.subject(user).issuer("https://idp.test/" + tenant).claim("tenant_id", tenant.toString()))
                .authorities(List.<GrantedAuthority>of(new SimpleGrantedAuthority("ROLE_" + role)))))
                .andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return out.isEmpty() ? null : om.readTree(out);
    }

    JsonNode admin(MockHttpServletRequestBuilder req, Object body, int expect) throws Exception {
        return call(req, body, bank, "admin1", "bank_admin", expect);
    }

    JsonNode officer(MockHttpServletRequestBuilder req, Object body, int expect) throws Exception {
        return call(req, body, bank, "officer1", "credit_officer", expect);
    }

    static Map<String, Object> protean(String user) {
        return Map.of("environment", "SANDBOX", "values", Map.of("userId", user, "signingKey", CERT.keyPem(), "signingCertificate", CERT.certificatePem()));
    }

    static Map<String, Object> setu(String secret) {
        return Map.of("environment", "SANDBOX", "values", Map.of("clientId", "demo-client", "clientSecret", secret, "productInstanceId", "demo-product"));
    }

    static final Map<String, Object> ON = Map.of("environment", "SANDBOX", "enabled", true);

    String propose(String provider, Object setting) throws Exception {
        return admin(put("/api/v1/admin/providers/" + provider), setting, 202).get("approvalId").asText();
    }

    JsonNode approve(String id, int expect) throws Exception {
        return call(post("/api/v1/approvals/" + id + "/approve"), Map.of("note", "ok"), bank, "admin2", "bank_admin", expect);
    }

    void connect(String provider, Object credentials) throws Exception {
        admin(put("/api/v1/admin/providers/" + provider + "/credentials"), credentials, 200);
        assertThat(admin(post("/api/v1/admin/providers/" + provider + "/test"), null, 200).get("ok").asBoolean()).isTrue();
        approve(propose(provider, ON), 200);
    }

    JsonNode provider(String id) throws Exception {
        for (JsonNode p : admin(get("/api/v1/admin/providers"), null, 200)) if (p.get("provider").asText().equals(id)) return p;
        throw new AssertionError(id);
    }

    /** Returns the check's base path. */
    String openCheck(String pan, String mobile, String kind, String provider, String purpose) throws Exception {
        String applicant = officer(post("/api/v1/applicants"), Map.of("fullName", "Synthetic Applicant", "dateOfBirth", "1990-01-01",
                "pan", pan, "mobile", mobile), 201).get("id").asText();
        officer(post("/api/v1/applicants/" + applicant + "/consents"), Map.of("purposes", List.of(purpose), "dataSources", List.of(kind),
                "noticeVersion", "v1", "language", "en", "channel", "OTP", "validUntil", Instant.now().plus(9, ChronoUnit.DAYS).toString(),
                "artefactSha256", "a".repeat(64)), 201);
        String kase = officer(post("/api/v1/cases"), Map.of("applicantId", applicant, "product", "HOME_LOAN", "checks",
                List.of(Map.of("kind", kind, "provider", provider, "purpose", purpose, "mandatory", true))), 201).get("id").asText();
        return "/api/v1/cases/" + kase + "/checks/" + officer(get("/api/v1/cases/" + kase), null, 200).get("checks").get(0).get("id").asText();
    }

    @Test
    void enterTestApproveThenVerifyPan() throws Exception {
        String url = "/api/v1/admin/providers/KYC_PROTEAN_PAN";
        assertThat(admin(put(url), ON, 409).get("code").asText()).isEqualTo("CREDENTIALS_MISSING");
        assertThat(admin(put(url + "/credentials"), Map.of("environment", "SANDBOX", "values", Map.of("userId", "DEMOBANK")), 409)
                .get("code").asText()).isEqualTo("CREDENTIALS_INCOMPLETE");

        // Wrong login: saved, but the test fails and it cannot go live.
        admin(put(url + "/credentials"), protean("WRONGONE"), 200);
        assertThat(admin(put(url), ON, 409).get("code").asText()).isEqualTo("CONNECTION_NOT_TESTED");
        assertThat(admin(post(url + "/test"), null, 200).get("ok").asBoolean()).isFalse();
        assertThat(admin(put(url), ON, 409).get("code").asText()).isEqualTo("CONNECTION_NOT_TESTED");

        connect("KYC_PROTEAN_PAN", protean("DEMOBANK"));
        assertThat(provider("KYC_PROTEAN_PAN").get("live").asBoolean()).isTrue();

        String check = openCheck("ABCDE7777F", "9876543210", "KYC", "KYC_PROTEAN_PAN", "KYC_VERIFICATION");
        assertThat(officer(post(check + "/run"), null, 200).get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(officer(get(check + "/result"), null, 200).get("event").asText()).isEqualTo("DEATH");
        JsonNode rec = officer(get(check.replaceAll("/checks/.*", "/recommendation")), null, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("REFER");
        assertThat(rec.get("reasons").toString()).contains("PAN_MARKED_DEATH");
    }

    @Test
    void secretsAreEncryptedNeverReturnedAndWipedWhenReplaced() throws Exception {
        connect("AA_SETU", setu("demo-secret"));
        String listing = admin(get("/api/v1/admin/providers"), null, 200).toString();
        assertThat(listing).doesNotContain("demo-secret").doesNotContain("demo-client");
        String first = provider("AA_SETU").get("liveCredentialId").asText();

        // A new version does not disturb the live one until it is approved.
        admin(put("/api/v1/admin/providers/AA_SETU/credentials"), setu("demo-secret"), 200);
        assertThat(provider("AA_SETU").get("liveCredentialId").asText()).isEqualTo(first);
        admin(post("/api/v1/admin/providers/AA_SETU/test"), null, 200);
        approve(propose("AA_SETU", ON), 200);

        try (var c = owner(); var st = c.createStatement()) {
            try (var rs = st.executeQuery("SELECT count(*), count(values_enc), count(*) FILTER (WHERE position(convert_to('demo-secret', 'UTF8') in values_enc) > 0) FROM provider_credential WHERE tenant_id = '" + bank + "'")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(2);
                assertThat(rs.getInt(2)).as("old version wiped").isEqualTo(1);
                assertThat(rs.getInt(3)).as("clear text").isZero();
            }
        }
        approve(propose("AA_SETU", Map.of("environment", "SANDBOX", "enabled", false)), 200);
        assertThat(provider("AA_SETU").hasNonNull("latest")).as("secrets wiped on disconnect").isFalse();
    }

    @Test
    void approvalCoversOneExactVersion() throws Exception {
        String url = "/api/v1/admin/providers/AA_SETU";
        admin(put(url + "/credentials"), setu("demo-secret"), 200);
        admin(post(url + "/test"), null, 200);
        String approval = propose("AA_SETU", ON);
        admin(put(url + "/credentials"), setu("demo-secret"), 200);
        admin(post(url + "/test"), null, 200);
        assertThat(approve(approval, 409).get("code").asText()).isEqualTo("CREDENTIALS_CHANGED");
    }

    @Test
    void bankStatementsAfterTheApplicantApproves() throws Exception {
        connect("AA_SETU", setu("demo-secret"));
        String check = openCheck("ABCDE1234F", "9876543210", "ACCOUNT_AGGREGATOR", "AA_SETU", "CREDIT_APPRAISAL");
        JsonNode started = officer(post(check + "/run"), null, 200);
        assertThat(started.get("status").asText()).isEqualTo("REQUESTED");
        String link = started.get("actionUrl").asText();
        assertThat(officer(post(check + "/refresh"), null, 200).get("status").asText()).isEqualTo("REQUESTED");
        assertThat(officer(get(check.replaceAll("/checks/.*", "")), null, 200).get("checks").get(0).get("actionUrl").asText()).isEqualTo(link);

        SIM.setConsent(link.substring(link.lastIndexOf('/') + 1), "ACTIVE");
        assertThat(officer(post(check + "/refresh"), null, 200).get("status").asText()).isEqualTo("REQUESTED"); // data session opened
        assertThat(officer(post(check + "/refresh"), null, 200).get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(officer(get(check + "/result"), null, 200).get("statements").get(0).get("avgMonthlyCredit").asInt()).isEqualTo(55000);
        assertThat(officer(post(check + "/refresh"), null, 409).get("code").asText()).isEqualTo("NOTHING_TO_REFRESH");
    }

    @Test
    void withdrawingConsentStopsAWaitingStatementRequest() throws Exception {
        connect("AA_SETU", setu("demo-secret"));
        String check = openCheck("ABCDE1234F", "9876543210", "ACCOUNT_AGGREGATOR", "AA_SETU", "CREDIT_APPRAISAL");
        officer(post(check + "/run"), null, 200);
        String consent;
        try (var c = owner(); var st = c.createStatement()) {
            try (var rs = st.executeQuery("SELECT id FROM consent WHERE tenant_id = '" + bank + "'")) {
                rs.next();
                consent = rs.getString(1);
            }
        }
        assertThat(officer(post("/api/v1/consents/" + consent + "/withdraw"), Map.of("reason", "APPLICANT_REQUEST"), 200).get("checksCancelled").asInt()).isEqualTo(1);
        assertThat(officer(post(check + "/refresh"), null, 409).get("code").asText()).isEqualTo("NOTHING_TO_REFRESH");
    }

    @Test
    void unspecifiedProvidersTakeNoCredentials() throws Exception {
        JsonNode cibil = provider("BUREAU_CIBIL");
        assertThat(cibil.get("readiness").asText()).isEqualTo("WAITING_FOR_PROVIDER");
        assertThat(cibil.get("fields")).isEmpty();
        assertThat(admin(put("/api/v1/admin/providers/BUREAU_CIBIL/credentials"), Map.of("environment", "UAT", "values", Map.of("memberId", "x")), 409)
                .get("code").asText()).isEqualTo("WAITING_FOR_PROVIDER");
    }

    @Test
    void testBanksAndLiveBanksNeverCross() throws Exception {
        assertThat(admin(put("/api/v1/admin/providers/KYC_PROTEAN_PAN/credentials"),
                Map.of("environment", "PRODUCTION", "values", Map.of("userId", "X")), 409).get("code").asText()).isEqualTo("ENVIRONMENT_UNSUPPORTED");
        UUID live = UUID.randomUUID();
        try (var c = owner(); var st = c.createStatement()) {
            st.execute("INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer) VALUES ('" + live + "', 'L" + live.toString().substring(0, 8)
                    + "', 'Live', 'UCB', 'PRODUCTION', 'https://idp.test/" + live + "')");
        }
        assertThat(call(put("/api/v1/admin/providers/KYC_PROTEAN_PAN/credentials"), protean("DEMOBANK"), live, "a", "bank_admin", 409)
                .get("code").asText()).isEqualTo("ENVIRONMENT_UNSUPPORTED");
    }

    @Test
    void onlyAdminsAndOnlyTheirOwnBank() throws Exception {
        officer(get("/api/v1/admin/providers"), null, 403);
        officer(put("/api/v1/admin/providers/AA_SETU/credentials"), setu("demo-secret"), 403);
        connect("AA_SETU", setu("demo-secret"));
        UUID other = tenant("SANDBOX", null);
        for (JsonNode p : call(get("/api/v1/admin/providers"), null, other, "x", "bank_admin", 200)) {
            assertThat(p.get("live").asBoolean()).isFalse();
            assertThat(p.hasNonNull("latest")).isFalse();
        }
    }

    @Test
    void setupScreenIsPublicButHoldsNoData() throws Exception {
        mvc.perform(get("/setup/index.html")).andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("script-src 'self'")));
        mvc.perform(get("/setup/sign-in").param("bank", "NOSUCH")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/providers")).andExpect(status().isUnauthorized());
    }
}
