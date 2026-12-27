package com.cvp.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cvp.app.selfreport.SelfReportNotice;
import com.cvp.app.selfreport.SelfReportRetentionJob;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Synthetic people only. Never put a real PAN or report here: the repository is public. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "cvp.self-service.issuer=https://idp.test/realms/consumer")
class SelfReportIT extends PostgresTestBase {
    static final String BASE = "/api/v1/me/credit-reports";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired SelfReportRetentionJob retention;

    UUID tenant;
    RequestPostProcessor asha;

    @BeforeEach
    void freshTenant() throws Exception {
        tenant = newTenant("CONSUMER");
        asha = PlatformFlowIT.as(tenant, "asha", "borrower");
        enableSandbox(tenant);
    }

    UUID newTenant(String type) throws Exception {
        UUID id = UUID.randomUUID();
        sql("INSERT INTO tenant (id, code, name, bank_type, environment) VALUES ('" + id + "', '" + id + "', 'T', '" + type + "', 'SANDBOX')");
        return id;
    }

    void enableSandbox(UUID t) throws Exception {
        JsonNode r = call(put("/api/v1/admin/providers/CONSUMER_BUREAU_SANDBOX"), Map.of("environment", "SANDBOX", "enabled", true),
                PlatformFlowIT.as(t, "op1", "bank_admin"), 202);
        call(post("/api/v1/approvals/" + r.get("approvalId").asText() + "/approve"), Map.of("note", "ok"), PlatformFlowIT.as(t, "op2", "bank_admin"), 200);
    }

    /** Runs as the schema owner with the tenant under test bound. The test owner is a superuser, so RLS does not filter. */
    void sql(String statement) throws Exception {
        try (Connection c = owner(); var st = c.createStatement()) {
            if (tenant != null) st.execute("SELECT set_config('app.tenant_id', '" + tenant + "', false)");
            st.execute(statement);
        }
    }

    String value(String query) throws Exception {
        try (Connection c = owner(); var st = c.createStatement()) {
            st.execute("SELECT set_config('app.tenant_id', '" + tenant + "', false)");
            try (var rs = st.executeQuery(query)) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    JsonNode call(MockHttpServletRequestBuilder req, Object body, RequestPostProcessor who, int expect) throws Exception {
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(body));
        String out = mvc.perform(req.with(who)).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return out.isEmpty() ? null : om.readTree(out);
    }

    static Map<String, Object> details(String pan) {
        return new HashMap<>(Map.of("fullName", "Asha Sample", "dateOfBirth", "1990-01-01", "pan", pan, "mobile", "9876543210",
                "noticeVersion", SelfReportNotice.VERSION, "consent", true));
    }

    String start(RequestPostProcessor who, String pan) throws Exception {
        JsonNode r = call(post(BASE), details(pan), who, 201);
        assertThat(r.get("status").asText()).isEqualTo("OTP_SENT");
        return r.get("id").asText();
    }

    JsonNode verify(RequestPostProcessor who, String id, String otp, int expect) throws Exception {
        return call(post(BASE + "/" + id + "/verify"), Map.of("otp", otp), who, expect);
    }

    String ready(RequestPostProcessor who, String pan) throws Exception {
        String id = start(who, pan);
        assertThat(verify(who, id, "123456", 200).get("status").asText()).isEqualTo("READY");
        return id;
    }

    @Test
    void consentOtpAndPdfDownload() throws Exception {
        String id = start(asha, "abcpe1234f");
        call(get(BASE + "/" + id + "/pdf"), null, asha, 404); // nothing before the OTP
        assertThat(verify(asha, id, "000000", 200).get("otpAttemptsLeft").asInt()).isEqualTo(2);
        JsonNode done = verify(asha, id, "123456", 200);
        assertThat(done.get("status").asText()).isEqualTo("READY");
        assertThat(done.get("sampleData").asBoolean()).isTrue();

        JsonNode view = call(get(BASE + "/" + id), null, asha, 200);
        assertThat(view.get("maskedPan").asText()).isEqualTo("XXXXXX234F");
        int score = view.get("report").get("score").asInt();

        byte[] pdf = mvc.perform(get(BASE + "/" + id + "/pdf").with(asha)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();
        String text = new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
        assertThat(text).contains("SAMPLE DATA", "Asha Sample", "XXXXXX234F", String.valueOf(score), "1,00,000").doesNotContain("ABCPE1234F");

        // Every step audited, chain intact, nothing personal in it or in the clear in the table.
        assertThat(call(get("/api/v1/audit/verify"), null, PlatformFlowIT.as(tenant, "aud", "auditor"), 200).get("intact").asBoolean()).isTrue();
        assertThat(value("SELECT string_agg(action, ',' ORDER BY seq) FROM audit_event WHERE target_id = '" + id + "'"))
                .isEqualTo("SELF_REPORT_CONSENTED,SELF_REPORT_OTP_SENT,SELF_REPORT_OTP_WRONG,SELF_REPORT_FETCHED,SELF_REPORT_VIEWED,SELF_REPORT_DOWNLOADED");
        assertThat(value("SELECT count(*) FROM self_report s WHERE s::text ~* 'ABCPE1234F|Asha Sample|9876543210' OR position('ABCPE1234F'::bytea in pan_enc) > 0")).isEqualTo("0");
        assertThat(value("SELECT mobile_enc IS NULL FROM self_report WHERE id = '" + id + "'")).isEqualTo("t");
    }

    @Test
    void onlyTheOwnerCanReachAReport() throws Exception {
        String id = ready(asha, "ABCPE1234F");
        UUID other = newTenant("CONSUMER");
        for (var who : new RequestPostProcessor[] {PlatformFlowIT.as(tenant, "ravi", "borrower"), PlatformFlowIT.as(other, "asha", "borrower")}) {
            call(get(BASE + "/" + id), null, who, 404);
            call(get(BASE + "/" + id + "/pdf"), null, who, 404);
            verify(who, id, "123456", 404);
            call(delete(BASE + "/" + id), null, who, 404);
            assertThat(call(get(BASE), null, who, 200)).isEmpty();
        }
        // Staff roles do not open it, even inside the same tenant.
        for (String role : new String[] {"credit_officer", "bank_admin", "auditor", "sanction_authority"}) {
            call(get(BASE + "/" + id + "/pdf"), null, PlatformFlowIT.as(tenant, "asha", role), 403);
        }
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void neverAvailableInsideABank() throws Exception {
        UUID bank = newTenant("UCB");
        assertThat(call(post(BASE), details("ABCPE1234F"), PlatformFlowIT.as(bank, "asha", "borrower"), 409).get("code").asText())
                .isEqualTo("NOT_A_CONSUMER_TENANT");
        assertThatThrownBy(() -> {
            try (Connection c = app(); var st = c.createStatement()) {
                st.execute("SELECT set_config('app.tenant_id', '" + bank + "', false)");
                st.execute("INSERT INTO self_report (id, tenant_id, subject, provider, status, notice_version, notice_sha256, consented_at, created_at) "
                        + "VALUES (gen_random_uuid(), '" + bank + "', 's', 'CONSUMER_BUREAU_SANDBOX', 'STARTING', 'v', repeat('a', 64), now(), now())");
            }
        }).hasMessageContaining("row-level security");
    }

    @Test
    void consentAndDetailsAreRequired() throws Exception {
        for (var bad : Map.<String, Object>of("consent", false, "pan", "ABCDE1234F", "mobile", "12345", "dateOfBirth", "2990-01-01", "fullName", "आशा").entrySet()) {
            var body = details("ABCPE1234F");
            body.put(bad.getKey(), bad.getValue());
            call(post(BASE), body, asha, 400);
        }
        var old = details("ABCPE1234F");
        old.put("noticeVersion", "OLD");
        assertThat(call(post(BASE), old, asha, 409).get("code").asText()).isEqualTo("NOTICE_OUTDATED");
        assertThat(value("SELECT count(*) FROM self_report WHERE tenant_id = cvp_current_tenant()")).isEqualTo("0");
    }

    @Test
    void threeWrongOtpsEndTheRequestAndWipeIt() throws Exception {
        String id = start(asha, "ABCPE1234F");
        verify(asha, id, "111111", 200);
        verify(asha, id, "111111", 200);
        assertThat(verify(asha, id, "111111", 200).get("status").asText()).isEqualTo("FAILED");
        assertThat(verify(asha, id, "123456", 409).get("code").asText()).isEqualTo("NOT_WAITING_FOR_OTP");
        assertThat(value("SELECT pan_enc IS NULL AND full_name_enc IS NULL FROM self_report WHERE id = '" + id + "'")).isEqualTo("t");
    }

    @Test
    void expiredOtpIsRefused() throws Exception {
        String id = start(asha, "ABCPE1234F");
        sql("UPDATE self_report SET otp_expires_at = now() - interval '1 second' WHERE id = '" + id + "'");
        assertThat(verify(asha, id, "123456", 409).get("code").asText()).isEqualTo("OTP_EXPIRED");
        assertThat(value("SELECT status FROM self_report WHERE id = '" + id + "'")).isEqualTo("FAILED");
    }

    @Test
    void noRecordAndBureauDownAreExplained() throws Exception {
        String none = start(asha, "ABCPE0000F");
        assertThat(verify(asha, none, "123456", 200).get("message").asText()).contains("no record");
        String down = start(asha, "ABCPE9999F");
        assertThat(verify(asha, down, "123456", 200).get("message").asText()).contains("could not be reached");
    }

    @Test
    void dailyLimitCountsThePersonAndThePan() throws Exception {
        for (int i = 0; i < 3; i++) call(delete(BASE + "/" + start(asha, "ABCPE1234F")), null, asha, 204); // deleting does not reset it
        assertThat(call(post(BASE), details("XYZPE5678K"), asha, 409).get("code").asText()).isEqualTo("DAILY_LIMIT");
        var ravi = PlatformFlowIT.as(tenant, "ravi", "borrower");
        assertThat(call(post(BASE), details("ABCPE1234F"), ravi, 409).get("code").asText()).isEqualTo("DAILY_LIMIT");
        start(ravi, "XYZPE5678K");
    }

    @Test
    void deleteWipesAtOnce() throws Exception {
        String id = ready(asha, "ABCPE1234F");
        call(delete(BASE + "/" + id), null, asha, 204);
        call(get(BASE + "/" + id + "/pdf"), null, asha, 404);
        assertThat(call(get(BASE), null, asha, 200)).isEmpty();
        assertThat(value("SELECT report_enc IS NULL AND raw_enc IS NULL AND pan_enc IS NULL AND withdrawn_at IS NOT NULL FROM self_report WHERE id = '" + id + "'")).isEqualTo("t");
    }

    @Test
    void expiredReportsAreHiddenThenPurged() throws Exception {
        String id = ready(asha, "ABCPE1234F");
        String abandoned = start(asha, "XYZPE5678K");
        assertThat(value("SELECT expires_at = (fetched_at AT TIME ZONE 'UTC' + interval '6 months') AT TIME ZONE 'UTC' FROM self_report WHERE id = '" + id + "'")).isEqualTo("t");
        sql("UPDATE self_report SET expires_at = now() - interval '1 second', created_at = created_at - interval '2 days'");
        call(get(BASE + "/" + id + "/pdf"), null, asha, 404); // before the job has run
        retention.run();
        for (String x : new String[] {id, abandoned}) {
            assertThat(value("SELECT status = 'DELETED' AND report_enc IS NULL AND pan_enc IS NULL AND pan_bidx IS NULL FROM self_report WHERE id = '" + x + "'")).isEqualTo("t");
        }
    }

    @Test
    void pageIsPublicAndLockedDown() throws Exception {
        mvc.perform(get("/my-report/index.html")).andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("connect-src 'self' https://idp.test;")));
        String config = mvc.perform(get("/my-report/config")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(om.readTree(config).get("clientId").asText()).isEqualTo("cvp-borrower");
        mvc.perform(post("/my-report/config")).andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 403));
    }
}
