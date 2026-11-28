package com.cvp.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class PlatformFlowIT extends PostgresTestBase {
    static final UUID BANK_A = UUID.randomUUID();
    static final UUID BANK_B = UUID.randomUUID();
    static final UUID BANK_PROD = UUID.randomUUID();
    static final String PROD_ISSUER = "https://idp.test/realms/prodb";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;

    @BeforeAll
    static void seedTenants() throws Exception {
        // Flyway runs on context start; tenants are seeded lazily in ensureTenants().
    }

    void ensureTenants() throws Exception {
        try (Connection c = owner(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")) {
            Object[][] rows = {{BANK_A, "SUCB", "Sample Urban Co-op Bank", "UCB", "SANDBOX", null},
                    {BANK_B, "KDCCB", "Sample District Central Co-op Bank", "DCCB", "SANDBOX", null},
                    {BANK_PROD, "PRODB", "Production Bank", "UCB", "PRODUCTION", PROD_ISSUER}};
            for (Object[] r : rows) {
                for (int i = 0; i < r.length; i++) ps.setObject(i + 1, r[i]);
                ps.executeUpdate();
            }
        }
    }

    static RequestPostProcessor as(UUID tenant, String user, String... roles) {
        return asFrom(null, tenant, user, roles);
    }

    static RequestPostProcessor asFrom(String issuer, UUID tenant, String user, String... roles) {
        java.util.List<org.springframework.security.core.GrantedAuthority> authorities = java.util.Arrays.stream(roles)
                .map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList();
        return jwt().jwt(j -> {
            j.subject(user).claim("tenant_id", tenant.toString());
            if (issuer != null) j.issuer(issuer);
        }).authorities(authorities);
    }

    JsonNode call(MockHttpServletRequestBuilder req, Object body, RequestPostProcessor who, int expect) throws Exception {
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body));
        String out = mvc.perform(req.with(who)).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return out.isEmpty() ? null : om.readTree(out);
    }

    UUID createApplicant(UUID tenant, String pan) throws Exception {
        var body = java.util.Map.of("fullName", "Synthetic Applicant", "dateOfBirth", "1990-01-01", "gender", "M",
                "pan", pan, "mobile", "9876543210", "address", "1 Test Street, Pune");
        return UUID.fromString(call(post("/api/v1/applicants"), body, as(tenant, "officer1", "credit_officer"), 201).get("id").asText());
    }

    UUID recordConsent(UUID tenant, UUID applicant, String... sources) throws Exception {
        var body = java.util.Map.of("purposes", java.util.List.of("CREDIT_APPRAISAL", "KYC_VERIFICATION"), "dataSources", java.util.List.of(sources),
                "noticeVersion", "SUCB-2026-11-v1", "language", "en", "channel", "OTP",
                "validUntil", Instant.now().plus(30, ChronoUnit.DAYS).toString(), "artefactSha256", "a".repeat(64));
        return UUID.fromString(call(post("/api/v1/applicants/" + applicant + "/consents"), body, as(tenant, "officer1", "credit_officer"), 201).get("id").asText());
    }

    /** Maker-checker: admin1 proposes, admin2 approves. */
    void enable(UUID tenant, String provider, int expect) throws Exception {
        JsonNode r = call(put("/api/v1/admin/providers/" + provider), java.util.Map.of("environment", "SANDBOX", "enabled", true),
                as(tenant, "admin1", "bank_admin"), expect);
        if (expect == 202) {
            call(post("/api/v1/approvals/" + r.get("approvalId").asText() + "/approve"), java.util.Map.of("note", "ok"),
                    as(tenant, "admin2", "bank_admin"), 200);
        }
    }

    static final java.util.List<java.util.Map<String, Object>> BUREAU_KYC = java.util.List.of(
            java.util.Map.of("kind", "BUREAU", "provider", "BUREAU_SANDBOX", "purpose", "CREDIT_APPRAISAL", "mandatory", true),
            java.util.Map.of("kind", "KYC", "provider", "KYC_SANDBOX", "purpose", "KYC_VERIFICATION", "mandatory", true));

    JsonNode openCase(UUID tenant, UUID applicant) throws Exception {
        return openCase(tenant, applicant, BUREAU_KYC);
    }

    JsonNode openCase(UUID tenant, UUID applicant, java.util.List<java.util.Map<String, Object>> checks) throws Exception {
        var body = java.util.Map.of("applicantId", applicant, "product", "HOME_LOAN", "checks", checks);
        UUID caseId = UUID.fromString(call(post("/api/v1/cases"), body, as(tenant, "officer1", "credit_officer"), 201).get("id").asText());
        return call(get("/api/v1/cases/" + caseId), null, as(tenant, "officer1", "credit_officer"), 200);
    }

    static String checkId(JsonNode kase, String kind) {
        for (JsonNode c : kase.get("checks")) if (c.get("kind").asText().equals(kind)) return c.get("id").asText();
        throw new AssertionError("no " + kind);
    }

    @Test
    void endToEndConsentGatedBureauAndKyc() throws Exception {
        ensureTenants();
        enable(BANK_A, "BUREAU_SANDBOX", 202);
        enable(BANK_A, "KYC_SANDBOX", 202);
        UUID applicant = createApplicant(BANK_A, "ABCDE1234F");
        JsonNode kase = openCase(BANK_A, applicant);
        String caseId = kase.get("id").asText();
        String bureau = checkId(kase, "BUREAU");
        String kyc = checkId(kase, "KYC");
        var officer = as(BANK_A, "officer1", "credit_officer");
        String run = "/api/v1/cases/" + caseId + "/checks/%s/run";

        // Hard gate: no consent, no bureau pull.
        JsonNode denied = call(post(run.formatted(bureau)), null, officer, 409);
        assertThat(denied.get("code").asText()).isEqualTo("CONSENT_NO_CONSENT");

        // Consent covering BUREAU only: bureau runs, KYC still blocked.
        recordConsent(BANK_A, applicant, "BUREAU");
        JsonNode ok = call(post(run.formatted(bureau)), null, officer, 200);
        assertThat(ok.get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(call(post(run.formatted(kyc)), null, officer, 409).get("code").asText()).isEqualTo("CONSENT_SOURCE_NOT_COVERED");

        // Never pull the same bureau check twice.
        assertThat(call(post(run.formatted(bureau)), null, officer, 409).get("code").asText()).isEqualTo("CHECK_COMPLETED");

        recordConsent(BANK_A, applicant, "KYC");
        assertThat(call(post(run.formatted(kyc)), null, officer, 200).get("status").asText()).isEqualTo("SUCCEEDED");

        JsonNode after = call(get("/api/v1/cases/" + caseId), null, officer, 200);
        assertThat(after.get("status").asText()).isEqualTo("READY_FOR_DECISION");
        JsonNode result = call(get("/api/v1/cases/" + caseId + "/checks/" + bureau + "/result"), null, officer, 200);
        assertThat(result.get("score").asInt()).isBetween(300, 900);

        // Other bank cannot see the case or applicant (RLS => 404, not 403, so ids are not confirmable).
        var otherOfficer = as(BANK_B, "officerB", "credit_officer");
        call(get("/api/v1/cases/" + caseId), null, otherOfficer, 404);
        call(get("/api/v1/applicants/" + applicant), null, otherOfficer, 404);
        call(post(run.formatted(bureau).replace(caseId, caseId)), null, otherOfficer, 404);

        // Role checks.
        call(get("/api/v1/audit/verify"), null, officer, 403);
        call(put("/api/v1/admin/providers/BUREAU_SANDBOX"), java.util.Map.of("environment", "SANDBOX", "enabled", false), officer, 403);

        // Audit chain intact and covers the flow.
        JsonNode v = call(get("/api/v1/audit/verify"), null, as(BANK_A, "aud1", "auditor"), 200);
        assertThat(v.get("intact").asBoolean()).isTrue();
        assertThat(v.get("events").asLong()).isGreaterThanOrEqualTo(10);

        // No PII in the database in clear text.
        try (Connection c = owner(); var st = c.createStatement();
             var rs = st.executeQuery("SELECT count(*) FROM applicant WHERE position(convert_to('ABCDE1234F', 'UTF8') in pan_enc) > 0 OR position(convert_to('9876543210', 'UTF8') in mobile_enc) > 0")) {
            rs.next();
            assertThat(rs.getInt(1)).isZero();
        }
        try (Connection c = owner(); var st = c.createStatement();
             var rs = st.executeQuery("SELECT count(*) FROM audit_event WHERE details_canonical LIKE '%ABCDE1234F%' OR details_canonical LIKE '%9876543210%'")) {
            rs.next();
            assertThat(rs.getInt(1)).isZero();
        }
    }

    @Test
    void bureauTimeoutIsNotAutoRetried() throws Exception {
        ensureTenants();
        enable(BANK_B, "BUREAU_SANDBOX", 202);
        UUID applicant = createApplicant(BANK_B, "ABCDE9999F");
        recordConsent(BANK_B, applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(BANK_B, applicant);
        var officer = as(BANK_B, "officerB", "credit_officer");
        String run = "/api/v1/cases/" + kase.get("id").asText() + "/checks/" + checkId(kase, "BUREAU") + "/run";
        assertThat(call(post(run), null, officer, 200).get("status").asText()).isEqualTo("OUTCOME_UNKNOWN");
        assertThat(call(post(run), null, officer, 409).get("code").asText()).isEqualTo("OUTCOME_UNKNOWN");
    }

    @Test
    void withdrawalCancelsPendingChecks() throws Exception {
        ensureTenants();
        enable(BANK_B, "KYC_SANDBOX", 202);
        UUID applicant = createApplicant(BANK_B, "ABCDE4321F");
        UUID consent = recordConsent(BANK_B, applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(BANK_B, applicant);
        var officer = as(BANK_B, "officerB", "credit_officer");
        JsonNode w = call(post("/api/v1/consents/" + consent + "/withdraw"), java.util.Map.of("reason", "APPLICANT_REQUEST"), officer, 200);
        assertThat(w.get("checksCancelled").asInt()).isEqualTo(2);
        String run = "/api/v1/cases/" + kase.get("id").asText() + "/checks/" + checkId(kase, "KYC") + "/run";
        assertThat(call(post(run), null, officer, 409).get("code").asText()).isEqualTo("CHECK_CANCELLED");
        call(post("/api/v1/consents/" + consent + "/withdraw"), java.util.Map.of("reason", "AGAIN"), officer, 409);
    }

    @Test
    void syntheticProvidersRefusedForProductionTenant() throws Exception {
        ensureTenants();
        JsonNode r = call(put("/api/v1/admin/providers/BUREAU_SANDBOX"), java.util.Map.of("environment", "SANDBOX", "enabled", true),
                asFrom(PROD_ISSUER, BANK_PROD, "adminP", "bank_admin"), 409);
        assertThat(r.get("code").asText()).isEqualTo("SYNTHETIC_IN_PRODUCTION");
    }

    @Test
    void productionTenantPinnedToItsIssuer() throws Exception {
        ensureTenants();
        call(get("/api/v1/approvals"), null, as(BANK_PROD, "adminP", "bank_admin"), 403);
        call(get("/api/v1/approvals"), null, asFrom("https://idp.test/realms/other", BANK_PROD, "adminP", "bank_admin"), 403);
        call(get("/api/v1/approvals"), null, asFrom(PROD_ISSUER, BANK_PROD, "adminP", "bank_admin"), 200);
    }

    @Test
    void makerCheckerRules() throws Exception {
        ensureTenants();
        UUID bank = UUID.randomUUID();
        try (Connection c = owner(); var st = c.createStatement()) {
            st.execute("INSERT INTO tenant (id, code, name, bank_type, environment) VALUES ('" + bank + "', 'MC" + bank.toString().substring(0, 6) + "', 'MC', 'UCB', 'SANDBOX')");
        }
        JsonNode r = call(put("/api/v1/admin/providers/BUREAU_SANDBOX"), java.util.Map.of("environment", "SANDBOX", "enabled", true),
                as(bank, "admin1", "bank_admin"), 202);
        String approve = "/api/v1/approvals/" + r.get("approvalId").asText() + "/approve";
        // Second proposal for same provider while one is pending.
        assertThat(call(put("/api/v1/admin/providers/BUREAU_SANDBOX"), java.util.Map.of("environment", "SANDBOX", "enabled", true),
                as(bank, "admin2", "bank_admin"), 409).get("code").asText()).isEqualTo("APPROVAL_ALREADY_PENDING");
        assertThat(call(post(approve), java.util.Map.of("note", "x"), as(bank, "admin1", "bank_admin"), 409).get("code").asText())
                .isEqualTo("SELF_APPROVAL_FORBIDDEN");
        assertThat(call(post(approve), java.util.Map.of("note", "x"), as(bank, "sa1", "sanction_authority"), 409).get("code").asText())
                .isEqualTo("CHECKER_ROLE_REQUIRED");
        call(post(approve), java.util.Map.of("note", "x"), as(UUID.randomUUID(), "admin2", "bank_admin"), 403); // unknown tenant
        call(post(approve), java.util.Map.of("note", "x"), as(BANK_A, "admin2", "bank_admin"), 404); // other bank
        call(post(approve), java.util.Map.of("note", "ok"), as(bank, "admin2", "bank_admin"), 200);
        assertThat(call(post(approve), java.util.Map.of("note", "again"), as(bank, "admin3", "bank_admin"), 409).get("code").asText())
                .isEqualTo("APPROVAL_NOT_PENDING");
    }

    @Test
    void decisionNeedsSanctionAuthorityApproval() throws Exception {
        ensureTenants();
        enable(BANK_A, "BUREAU_SANDBOX", 202);
        enable(BANK_A, "KYC_SANDBOX", 202);
        UUID applicant = createApplicant(BANK_A, "PQRST2222F"); // suit filed fixture -> REJECT recommendation
        recordConsent(BANK_A, applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(BANK_A, applicant);
        String caseId = kase.get("id").asText();
        var officer = as(BANK_A, "officer1", "credit_officer");
        String decide = "/api/v1/cases/" + caseId + "/decision";
        assertThat(call(post(decide), java.util.Map.of("outcome", "REJECT"), officer, 409).get("code").asText()).isEqualTo("CASE_NOT_READY");
        for (String k : java.util.List.of("BUREAU", "KYC")) {
            call(post("/api/v1/cases/" + caseId + "/checks/" + checkId(kase, k) + "/run"), null, officer, 200);
        }
        JsonNode rec = call(get("/api/v1/cases/" + caseId + "/recommendation"), null, officer, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("REJECT");
        assertThat(rec.get("reasons").toString()).contains("BUREAU_SUIT_FILED");

        // Overriding the recommendation needs reason codes.
        assertThat(call(post(decide), java.util.Map.of("outcome", "APPROVE"), officer, 409).get("code").asText()).isEqualTo("OVERRIDE_NEEDS_REASON");
        JsonNode p = call(post(decide), java.util.Map.of("outcome", "REJECT", "notes", "Suit filed by previous lender"), officer, 202);
        String approval = "/api/v1/approvals/" + p.get("approvalId").asText();
        assertThat(call(get("/api/v1/cases/" + caseId), null, officer, 200).get("status").asText()).isEqualTo("PENDING_APPROVAL");

        // Officer cannot sanction; bank_admin is not the checker role for decisions.
        call(post(approval + "/approve"), java.util.Map.of("note", "x"), officer, 403);
        assertThat(call(post(approval + "/approve"), java.util.Map.of("note", "x"), as(BANK_A, "admin2", "bank_admin"), 409)
                .get("code").asText()).isEqualTo("CHECKER_ROLE_REQUIRED");
        // Returned to maker, then re-proposed and approved.
        call(post(approval + "/reject"), java.util.Map.of("note", "add field visit note"), as(BANK_A, "sa1", "sanction_authority"), 200);
        assertThat(call(get("/api/v1/cases/" + caseId), null, officer, 200).get("status").asText()).isEqualTo("READY_FOR_DECISION");
        JsonNode p2 = call(post(decide), java.util.Map.of("outcome", "REJECT"), officer, 202);
        call(post("/api/v1/approvals/" + p2.get("approvalId").asText() + "/approve"), java.util.Map.of("note", "agreed"),
                as(BANK_A, "sa1", "sanction_authority"), 200);
        assertThat(call(get("/api/v1/cases/" + caseId), null, officer, 200).get("status").asText()).isEqualTo("DECIDED");
        try (Connection c = owner(); var st = c.createStatement();
             var rs = st.executeQuery("SELECT outcome, decided_by, approved_by FROM case_decision WHERE case_id = '" + caseId + "'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("REJECT");
            assertThat(rs.getString(2)).isEqualTo("officer1");
            assertThat(rs.getString(3)).isEqualTo("sa1");
        }
        assertThat(call(get("/api/v1/audit/verify"), null, as(BANK_A, "aud1", "auditor"), 200).get("intact").asBoolean()).isTrue();
    }

    @Test
    void aadhaarOtpFlowStoresOnlyLast4() throws Exception {
        ensureTenants();
        enable(BANK_B, "AADHAAR_SANDBOX", 202);
        UUID applicant = createApplicant(BANK_B, "LMNOP6789F");
        recordConsent(BANK_B, applicant, "AADHAAR");
        JsonNode kase = openCase(BANK_B, applicant, java.util.List.of(
                java.util.Map.of("kind", "AADHAAR", "provider", "AADHAAR_SANDBOX", "purpose", "KYC_VERIFICATION", "mandatory", true)));
        String base = "/api/v1/cases/" + kase.get("id").asText() + "/checks/" + checkId(kase, "AADHAAR");
        var officer = as(BANK_B, "officerB", "credit_officer");
        String number = "98765432101" + com.cvp.core.pii.Verhoeff.checkDigit("98765432101");

        assertThat(call(post(base + "/run"), null, officer, 409).get("code").asText()).isEqualTo("AADHAAR_INPUT_REQUIRED");
        call(post(base + "/aadhaar/otp"), java.util.Map.of("aadhaarNumber", "12345"), officer, 400);
        assertThat(call(post(base + "/aadhaar/otp"), java.util.Map.of("aadhaarNumber", number), officer, 200).get("status").asText()).isEqualTo("PENDING");
        assertThat(call(post(base + "/aadhaar/verify"), java.util.Map.of("aadhaarNumber", number, "otp", "000000"), officer, 200)
                .get("status").asText()).isEqualTo("FAILED_RETRYABLE");
        assertThat(call(post(base + "/aadhaar/verify"), java.util.Map.of("aadhaarNumber", number, "otp", "123456"), officer, 200)
                .get("status").asText()).isEqualTo("SUCCEEDED");

        JsonNode a = call(get("/api/v1/applicants/" + applicant), null, officer, 200);
        assertThat(a.get("aadhaarLast4").asText()).isEqualTo(number.substring(8));
        try (Connection c = owner(); var st = c.createStatement()) {
            for (String q : java.util.List.of(
                    "SELECT count(*) FROM audit_event WHERE details_canonical LIKE '%" + number + "%'",
                    "SELECT count(*) FROM verification_check WHERE coalesce(vendor_ref,'') LIKE '%" + number + "%' OR raw_enc IS NOT NULL AND kind = 'AADHAAR'",
                    "SELECT count(*) FROM approval_request WHERE payload_canonical LIKE '%" + number + "%'")) {
                try (var rs = st.executeQuery(q)) {
                    rs.next();
                    assertThat(rs.getInt(1)).as(q).isZero();
                }
            }
        }
    }

    @Test
    void unknownTenantAndMissingTokenRejected() throws Exception {
        ensureTenants();
        mvc.perform(get("/api/v1/cases/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        call(get("/api/v1/cases/" + UUID.randomUUID()), null, as(UUID.randomUUID(), "x", "credit_officer"), 403);
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }
}
