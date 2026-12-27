package com.cvp.app;

import static com.cvp.app.PlatformFlowIT.as;
import static com.cvp.app.PlatformFlowIT.checkId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Behaviour that maps to controls C1-C4 in docs/compliance/loan-lifecycle-feature-verification.md.
 * Every provider here is a sandbox adapter. Each test uses its own tenant.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoanLifecycleControlsIT extends PostgresTestBase {
    static final Map<String, Object> BUREAU = check("BUREAU", "BUREAU_SANDBOX", "CREDIT_APPRAISAL");
    static final Map<String, Object> KYC = check("KYC", "KYC_SANDBOX", "KYC_VERIFICATION");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;

    UUID bank;
    RequestPostProcessor officer;
    RequestPostProcessor sanctioner;

    @BeforeEach
    void newBank() throws Exception {
        bank = UUID.randomUUID();
        sql("INSERT INTO tenant (id, code, name, bank_type, environment) VALUES ('" + bank + "', 'LL" + bank + "', 'Synthetic Bank', 'UCB', 'SANDBOX')");
        officer = as(bank, "officer1", "credit_officer");
        sanctioner = as(bank, "sa1", "sanction_authority");
    }

    static Map<String, Object> check(String kind, String provider, String purpose) {
        return Map.of("kind", kind, "provider", provider, "purpose", purpose, "mandatory", true);
    }

    static void sql(String statement) throws SQLException {
        try (Connection c = owner(); var st = c.createStatement()) {
            st.execute(statement);
        }
    }

    static String queryString(String query) throws SQLException {
        try (Connection c = owner(); var st = c.createStatement(); var rs = st.executeQuery(query)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    int auditCount(String action, String actor) throws SQLException {
        return Integer.parseInt(queryString("SELECT count(*) FROM audit_event WHERE tenant_id = '" + bank + "' AND action = '" + action
                + "' AND actor = '" + actor + "'"));
    }

    MockHttpServletResponse send(MockHttpServletRequestBuilder req, Object body, RequestPostProcessor who) throws Exception {
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body));
        return mvc.perform(req.with(who)).andReturn().getResponse();
    }

    JsonNode call(MockHttpServletRequestBuilder req, Object body, RequestPostProcessor who, int expect) throws Exception {
        MockHttpServletResponse r = send(req, body, who);
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(expect);
        return r.getContentAsString().isEmpty() ? null : om.readTree(r.getContentAsString());
    }

    void enable(String... providers) throws Exception {
        for (String p : providers) {
            JsonNode r = call(put("/api/v1/admin/providers/" + p), Map.of("environment", "SANDBOX", "enabled", true), as(bank, "admin1", "bank_admin"), 202);
            call(post("/api/v1/approvals/" + r.get("approvalId").asText() + "/approve"), Map.of("note", "ok"), as(bank, "admin2", "bank_admin"), 200);
        }
    }

    UUID applicant(String name, String pan) throws Exception {
        return id(call(post("/api/v1/applicants"), Map.of("fullName", name, "dateOfBirth", "1990-01-01", "gender", "F", "pan", pan,
                "mobile", "9876543210", "address", "1 Test Street, Pune"), officer, 201));
    }

    Map<String, Object> consentBody(Instant validUntil, List<String> purposes, List<String> sources) {
        return Map.of("purposes", purposes, "dataSources", sources, "noticeVersion", "v1", "language", "en", "channel", "OTP",
                "validUntil", validUntil.toString(), "artefactSha256", "a".repeat(64));
    }

    UUID consent(UUID applicant, String... sources) throws Exception {
        return id(call(post("/api/v1/applicants/" + applicant + "/consents"), consentBody(Instant.now().plus(30, ChronoUnit.DAYS),
                List.of("CREDIT_APPRAISAL", "KYC_VERIFICATION", "INCOME_VERIFICATION"), List.of(sources)), officer, 201));
    }

    @SafeVarargs
    final JsonNode openCase(UUID applicant, String product, Map<String, Object>... checks) throws Exception {
        UUID caseId = id(call(post("/api/v1/cases"), Map.of("applicantId", applicant, "product", product, "checks", List.of(checks)), officer, 201));
        return kase(caseId.toString());
    }

    JsonNode kase(String caseId) throws Exception {
        return call(get("/api/v1/cases/" + caseId), null, officer, 200);
    }

    JsonNode run(JsonNode kase, String kind, int expect) throws Exception {
        return call(post("/api/v1/cases/" + kase.get("id").asText() + "/checks/" + checkId(kase, kind) + "/run"), null, officer, expect);
    }

    /** Case with both sandbox checks run and ready for a decision. */
    JsonNode readyCase(String name, String pan) throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant(name, pan);
        consent(applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", BUREAU, KYC);
        run(kase, "BUREAU", 200);
        run(kase, "KYC", 200);
        JsonNode ready = kase(kase.get("id").asText());
        assertThat(ready.get("status").asText()).isEqualTo("READY_FOR_DECISION");
        return ready;
    }

    String propose(JsonNode kase, String outcome, List<String> reasonCodes) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("outcome", outcome));
        if (reasonCodes != null) body.put("reasonCodes", reasonCodes);
        return call(post("/api/v1/cases/" + kase.get("id").asText() + "/decision"), body, officer, 202).get("approvalId").asText();
    }

    static UUID id(JsonNode created) {
        return UUID.fromString(created.get("id").asText());
    }

    // ---- C1: KYC

    @ParameterizedTest
    @CsvSource({"Synthetic MISMATCH, ABCDE1234F, KYC_NAME_MISMATCH", "Synthetic Applicant, ABCDE5555F, PAN_INOPERATIVE",
            "Synthetic Applicant, ABCDE0000F, KYC_DOCUMENT_INVALID"})
    void kycDiscrepancyIsFlaggedInRecommendation(String name, String pan, String reason) throws Exception {
        JsonNode kase = readyCase(name, pan);
        JsonNode rec = call(get("/api/v1/cases/" + kase.get("id").asText() + "/recommendation"), null, officer, 200);
        assertThat(rec.get("reasons").toString()).contains(reason);
        assertThat(rec.get("outcome").asText()).isNotEqualTo("APPROVE");
    }

    @Test
    void consentMustBeUnexpiredAndCoverThePurpose() throws Exception {
        enable("KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        String url = "/api/v1/applicants/" + applicant + "/consents";
        JsonNode expired = call(post(url), consentBody(Instant.now().minusSeconds(60), List.of("KYC_VERIFICATION"), List.of("KYC")), officer, 409);
        assertThat(expired.get("code").asText()).isEqualTo("CONSENT_EXPIRED");

        call(post(url), consentBody(Instant.now().plusSeconds(3600), List.of("CREDIT_APPRAISAL"), List.of("KYC")), officer, 201);
        JsonNode kase = openCase(applicant, "PERSONAL_LOAN", KYC);
        assertThat(run(kase, "KYC", 409).get("code").asText()).isEqualTo("CONSENT_PURPOSE_NOT_COVERED");
        assertThat(auditCount("CHECK_BLOCKED", "officer1")).isEqualTo(1);
    }

    @Test
    void piiAndResultReadsAreAuditedWithTheReader() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE1234F");
        var auditor = as(bank, "aud1", "auditor");
        call(get("/api/v1/applicants/" + kase.get("applicantId").asText()), null, auditor, 200);
        call(get("/api/v1/cases/" + kase.get("id").asText() + "/checks/" + checkId(kase, "BUREAU") + "/result"), null, auditor, 200);
        assertThat(auditCount("PII_VIEWED", "aud1")).isEqualTo(1);
        assertThat(auditCount("CHECK_RESULT_VIEWED", "aud1")).isEqualTo(1);
    }

    // ---- C2: provider control

    @Test
    void checkBlockedAndAuditedWhenProviderNotEnabled() throws Exception {
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        consent(applicant, "BUREAU");
        JsonNode kase = openCase(applicant, "PERSONAL_LOAN", BUREAU);
        assertThat(run(kase, "BUREAU", 409).get("code").asText()).isEqualTo("PROVIDER_NOT_ENABLED");
        assertThat(auditCount("CHECK_BLOCKED", "officer1")).isEqualTo(1);
        assertThat(queryString("SELECT count(*) FROM check_attempt WHERE tenant_id = '" + bank + "'")).isEqualTo("0");
    }

    // ---- C3: bureau and income checks

    @Test
    void thinBureauFileIsReferred() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE1111F");
        JsonNode rec = call(get("/api/v1/cases/" + kase.get("id").asText() + "/recommendation"), null, officer, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("REFER");
        assertThat(rec.get("reasons").toString()).contains("BUREAU_THIN_FILE");
    }

    @Test
    void repeatedBureauFailureStopsAtFiveAttempts() throws Exception {
        enable("BUREAU_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE8888F");
        consent(applicant, "BUREAU");
        JsonNode kase = openCase(applicant, "PERSONAL_LOAN", BUREAU);
        for (int i = 0; i < 5; i++) assertThat(run(kase, "BUREAU", 200).get("status").asText()).isEqualTo("FAILED_RETRYABLE");
        assertThat(run(kase, "BUREAU", 409).get("code").asText()).isEqualTo("MAX_ATTEMPTS");
        JsonNode after = kase(kase.get("id").asText());
        assertThat(after.get("checks").get(0).get("status").asText()).isEqualTo("FAILED_FINAL");
        assertThat(after.get("status").asText()).isEqualTo("READY_FOR_DECISION");
    }

    @Test
    void accountAggregatorCheckIsRefusedUntilTheFlowIsBuilt() throws Exception {
        enable("AA_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        consent(applicant, "ACCOUNT_AGGREGATOR");
        JsonNode kase = openCase(applicant, "PERSONAL_LOAN", check("ACCOUNT_AGGREGATOR", "AA_SANDBOX", "INCOME_VERIFICATION"));
        assertThat(run(kase, "ACCOUNT_AGGREGATOR", 409).get("code").asText()).isEqualTo("KIND_NOT_RUNNABLE");
        assertThat(kase(kase.get("id").asText()).get("checks").get(0).get("status").asText()).isEqualTo("PENDING");
    }

    /** All five loan types share one flow; there is no product-specific check plan yet. */
    @ParameterizedTest
    @ValueSource(strings = {"PERSONAL_LOAN", "BUSINESS_LOAN", "HOME_LOAN", "VEHICLE_LOAN", "EDUCATION_LOAN"})
    void bureauAndPanChecksRunForEachLoanType(String product) throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        consent(applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(applicant, product, BUREAU, KYC);
        assertThat(run(kase, "BUREAU", 200).get("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(run(kase, "KYC", 200).get("status").asText()).isEqualTo("SUCCEEDED");
        JsonNode after = kase(kase.get("id").asText());
        assertThat(after.get("product").asText()).isEqualTo(product);
        assertThat(after.get("status").asText()).isEqualTo("READY_FOR_DECISION");
    }

    /** CaseService.reevaluate: ready once every mandatory check is terminal, and CANCELLED is terminal. */
    @Test
    void withdrawalAfterPartialCompletionDoesNotStrandTheCase() throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        UUID consent = consent(applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", BUREAU, KYC);
        run(kase, "BUREAU", 200);
        call(post("/api/v1/consents/" + consent + "/withdraw"), Map.of("reason", "APPLICANT_REQUEST"), officer, 200);
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isIn("READY_FOR_DECISION", "WITHDRAWN");
    }

    // ---- C4: sanction and pre-sanction record

    @Test
    void overrideReasonAndRecommendationAreKeptWithTheDecision() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE2222F");
        String approval = propose(kase, "APPROVE", List.of("COLLATERAL_STRONG"));
        call(post("/api/v1/approvals/" + approval + "/approve"), Map.of("note", "ok"), sanctioner, 200);
        assertThat(queryString("SELECT outcome || '|' || recommendation || '|' || array_to_string(reason_codes, ',') || '|' || decided_by || '|' || approved_by "
                + "FROM case_decision WHERE case_id = '" + kase.get("id").asText() + "'")).isEqualTo("APPROVE|REJECT|COLLATERAL_STRONG|officer1|sa1");
    }

    @Test
    void onlyAnOfficerCanProposeADecision() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE2222F");
        String url = "/api/v1/cases/" + kase.get("id").asText() + "/decision";
        for (String role : List.of("sanction_authority", "auditor", "bank_admin", "field_agent")) {
            call(post(url), Map.of("outcome", "REJECT"), as(bank, "u-" + role, role), 403);
        }
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("READY_FOR_DECISION");
    }

    @Test
    void expiredApprovalIsNotApplied() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE2222F");
        String approval = propose(kase, "REJECT", null);
        expire(approval);
        send(post("/api/v1/approvals/" + approval + "/approve"), Map.of("note", "late"), sanctioner);
        assertThat(queryString("SELECT status FROM approval_request WHERE id = '" + approval + "'")).isEqualTo("EXPIRED");
        assertThat(queryString("SELECT count(*) FROM case_decision WHERE case_id = '" + kase.get("id").asText() + "'")).isEqualTo("0");
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("READY_FOR_DECISION");
    }

    /** The sanction authority must not be told an approval went through when it expired and nothing was sanctioned. */
    @Test
    void approvingAnExpiredRequestIsNotReportedAsDone() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE2222F");
        String approval = propose(kase, "REJECT", null);
        expire(approval);
        MockHttpServletResponse r = send(post("/api/v1/approvals/" + approval + "/approve"), Map.of("note", "late"), sanctioner);
        assertThat(r.getContentAsString()).doesNotContain("\"DONE\"");
    }

    @Test
    void alteredApprovalPayloadIsNotApplied() throws Exception {
        JsonNode kase = readyCase("Synthetic Applicant", "ABCDE2222F");
        String approval = propose(kase, "REJECT", null);
        sql("UPDATE approval_request SET payload_canonical = replace(payload_canonical, '\"outcome\":\"REJECT\"', '\"outcome\":\"APPROVE\"') WHERE id = '" + approval + "'");
        assertThat(queryString("SELECT payload_canonical FROM approval_request WHERE id = '" + approval + "'")).contains("\"outcome\":\"APPROVE\"");
        call(post("/api/v1/approvals/" + approval + "/approve"), Map.of("note", "ok"), sanctioner, 500);
        assertThat(queryString("SELECT count(*) FROM case_decision WHERE case_id = '" + kase.get("id").asText() + "'")).isEqualTo("0");
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("PENDING_APPROVAL");
    }

    // ---- C12: access

    @Test
    void suspendedBankIsLockedOut() throws Exception {
        call(get("/api/v1/approvals"), null, as(bank, "aud1", "auditor"), 200);
        sql("UPDATE tenant SET status = 'SUSPENDED' WHERE id = '" + bank + "'");
        call(get("/api/v1/approvals"), null, as(bank, "aud1", "auditor"), 403);
    }

    static void expire(String approval) throws SQLException {
        sql("UPDATE approval_request SET made_at = now() - interval '73 hours', expires_at = now() - interval '1 hour' WHERE id = '" + approval + "'");
    }
}
