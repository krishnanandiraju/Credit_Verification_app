package com.cvp.app;

import static com.cvp.app.PlatformFlowIT.as;
import static com.cvp.app.PlatformFlowIT.checkId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    @Test
    void withdrawalAfterPartialCompletionDoesNotStrandTheCase() throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        UUID consent = consent(applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", BUREAU, KYC);
        run(kase, "BUREAU", 200);
        call(post("/api/v1/consents/" + consent + "/withdraw"), Map.of("reason", "APPLICANT_REQUEST"), officer, 200);
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("WITHDRAWN");
        JsonNode decision = call(post("/api/v1/cases/" + kase.get("id").asText() + "/decision"), Map.of("outcome", "REFER"), officer, 409);
        assertThat(decision.get("code").asText()).isEqualTo("CASE_NOT_READY");
        assertThat(auditCount("CASE_STATUS_CHANGED", "officer1")).isEqualTo(2);
    }

    /** The PAN check has its own consent, but the case is over once the bureau check is lost. */
    @Test
    void endedCaseRunsNoFurtherChecks() throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        UUID bureauConsent = consent(applicant, "BUREAU");
        consent(applicant, "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", BUREAU, KYC);
        JsonNode w = call(post("/api/v1/consents/" + bureauConsent + "/withdraw"), Map.of("reason", "APPLICANT_REQUEST"), officer, 200);
        assertThat(w.get("checksCancelled").asInt()).isEqualTo(2);
        assertThat(run(kase, "KYC", 409).get("code").asText()).isEqualTo("CHECK_CANCELLED");
    }

    @Test
    void losingOnlyAnOptionalCheckDoesNotEndTheCase() throws Exception {
        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        consent(applicant, "BUREAU");
        UUID kycConsent = consent(applicant, "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", BUREAU, optional(KYC));
        call(post("/api/v1/consents/" + kycConsent + "/withdraw"), Map.of("reason", "APPLICANT_REQUEST"), officer, 200);
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("AWAITING_CONSENT");
        run(kase, "BUREAU", 200);
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("READY_FOR_DECISION");
    }

    // ---- C3.7: the bank sets the checks

    static Map<String, Object> optional(Map<String, Object> check) {
        Map<String, Object> c = new HashMap<>(check);
        c.put("mandatory", false);
        return c;
    }

    void policy(String product, String... required) throws Exception {
        JsonNode r = call(put("/api/v1/admin/check-policies/" + product), Map.of("requiredChecks", List.of(required)), as(bank, "admin1", "bank_admin"), 202);
        call(post("/api/v1/approvals/" + r.get("approvalId").asText() + "/approve"), Map.of("note", "ok"), as(bank, "admin2", "bank_admin"), 200);
    }

    @SafeVarargs
    final String refusedCase(UUID applicant, String product, Map<String, Object>... checks) throws Exception {
        return call(post("/api/v1/cases"), Map.of("applicantId", applicant, "product", product, "checks", List.of(checks)), officer, 409).get("code").asText();
    }

    @Test
    void officerCannotSkipOrDowngradeARequiredCheck() throws Exception {
        policy("HOME_LOAN", "BUREAU", "KYC");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE2222F");
        assertThat(refusedCase(applicant, "HOME_LOAN", KYC)).isEqualTo("REQUIRED_CHECK_MISSING");
        // Another product name is not a way round.
        assertThat(refusedCase(applicant, "HOME_LOAN_2", KYC)).isEqualTo("PRODUCT_NOT_CONFIGURED");

        enable("BUREAU_SANDBOX", "KYC_SANDBOX");
        consent(applicant, "BUREAU", "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", optional(BUREAU), optional(KYC));
        assertThat(kase.get("checks")).allSatisfy(c -> assertThat(c.get("mandatory").asBoolean()).isTrue());
        run(kase, "KYC", 200);
        assertThat(kase(kase.get("id").asText()).get("status").asText()).isEqualTo("IN_PROGRESS");
        run(kase, "BUREAU", 200);
        JsonNode rec = call(get("/api/v1/cases/" + kase.get("id").asText() + "/recommendation"), null, officer, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("REJECT");
        assertThat(rec.get("reasons").toString()).contains("BUREAU_SUIT_FILED").doesNotContain("NO_CHECK_POLICY");
    }

    /** Suit-filed borrower, bureau check left out, bank has set no policy: must not come back as a clean approval. */
    @Test
    void clearResultsAreReferredWhileTheBankHasNoPolicy() throws Exception {
        enable("KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE2222F");
        consent(applicant, "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", optional(KYC));
        run(kase, "KYC", 200);
        JsonNode rec = call(get("/api/v1/cases/" + kase.get("id").asText() + "/recommendation"), null, officer, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("REFER");
        assertThat(rec.get("reasons").toString()).contains("NO_CHECK_POLICY");
        JsonNode override = call(post("/api/v1/cases/" + kase.get("id").asText() + "/decision"), Map.of("outcome", "APPROVE"), officer, 409);
        assertThat(override.get("code").asText()).isEqualTo("OVERRIDE_NEEDS_REASON");
    }

    @Test
    void cleanCaseUnderAPolicyIsApproved() throws Exception {
        policy("HOME_LOAN", "KYC");
        enable("KYC_SANDBOX");
        UUID applicant = applicant("Synthetic Applicant", "ABCDE1234F");
        consent(applicant, "KYC");
        JsonNode kase = openCase(applicant, "HOME_LOAN", KYC);
        run(kase, "KYC", 200);
        JsonNode rec = call(get("/api/v1/cases/" + kase.get("id").asText() + "/recommendation"), null, officer, 200);
        assertThat(rec.get("outcome").asText()).isEqualTo("APPROVE");
    }

    @Test
    void policyChangeNeedsASecondAdminAndKeepsItsHistory() throws Exception {
        String url = "/api/v1/admin/check-policies/HOME_LOAN";
        Map<String, Object> body = Map.of("requiredChecks", List.of("BUREAU"));
        call(put(url), body, officer, 403);
        call(put("/api/v1/admin/check-policies/home loan"), body, as(bank, "admin1", "bank_admin"), 400);
        call(put(url), Map.of("requiredChecks", List.of()), as(bank, "admin1", "bank_admin"), 400);
        assertThat(call(put(url), Map.of("requiredChecks", List.of("SMS")), as(bank, "admin1", "bank_admin"), 409).get("code").asText()).isEqualTo("NOT_A_CHECK");

        String approve = "/api/v1/approvals/" + call(put(url), body, as(bank, "admin1", "bank_admin"), 202).get("approvalId").asText() + "/approve";
        assertThat(call(get("/api/v1/check-policies"), null, officer, 200)).isEmpty();
        assertThat(call(post(approve), Map.of("note", "x"), as(bank, "admin1", "bank_admin"), 409).get("code").asText()).isEqualTo("SELF_APPROVAL_FORBIDDEN");
        assertThat(call(post(approve), Map.of("note", "x"), sanctioner, 409).get("code").asText()).isEqualTo("CHECKER_ROLE_REQUIRED");
        call(post(approve), Map.of("note", "ok"), as(bank, "admin2", "bank_admin"), 200);

        policy("HOME_LOAN", "BUREAU", "KYC");
        JsonNode current = call(get("/api/v1/check-policies"), null, as(bank, "aud1", "auditor"), 200);
        assertThat(current).hasSize(1);
        assertThat(current.get(0).get("version").asInt()).isEqualTo(2);
        assertThat(current.get(0).get("requiredChecks").toString()).isEqualTo("[\"BUREAU\",\"KYC\"]");
        assertThat(queryString("SELECT count(*) FROM check_policy WHERE tenant_id = '" + bank + "'")).isEqualTo("2");
        // Another bank sees nothing, and the application cannot rewrite a version.
        UUID other = UUID.randomUUID();
        sql("INSERT INTO tenant (id, code, name, bank_type, environment) VALUES ('" + other + "', 'LL" + other + "', 'Other Bank', 'UCB', 'SANDBOX')");
        assertThat(call(get("/api/v1/check-policies"), null, as(other, "aud2", "auditor"), 200)).isEmpty();
        try (Connection c = app()) {
            DatabaseSecurityIT.bind(c, bank);
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE check_policy SET required_checks = '{KYC}'")).hasMessageContaining("permission denied");
        }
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
        assertThat(r.getStatus()).isEqualTo(409);
        assertThat(om.readTree(r.getContentAsString()).get("code").asText()).isEqualTo("APPROVAL_EXPIRED");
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
