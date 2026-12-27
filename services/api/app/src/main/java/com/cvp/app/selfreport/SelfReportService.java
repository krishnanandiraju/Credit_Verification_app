package com.cvp.app.selfreport;

import com.cvp.app.audit.AuditService;
import com.cvp.app.providers.AdapterRegistry;
import com.cvp.app.providers.CredentialVault;
import com.cvp.app.providers.ProviderConfigService;
import com.cvp.app.providers.ProviderConfigService.ProviderConfig;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.crypto.BlindIndex;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.crypto.Hashing;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.ConsumerBureauAdapter;
import com.cvp.core.port.ConsumerReportRequest;
import com.cvp.core.port.ConsumerReportResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A signed-in person fetches their own report: consent, OTP from the bureau, download, delete.
 * Every query is limited to the caller's token subject; someone else's id is a 404. Vendor calls run
 * outside DB transactions, as in CheckRunner.
 */
@Service
public class SelfReportService {
    private static final Logger log = LoggerFactory.getLogger(SelfReportService.class);
    static final int MAX_REQUESTS_PER_DAY = 3;
    static final int MAX_OTP_ATTEMPTS = 3;
    static final Duration OTP_TTL = Duration.ofMinutes(10);
    static final int RETENTION_MONTHS = 6;

    /** Clears everything personal. pan_bidx stays for the daily limit; the purge job removes it. */
    private static final String WIPE = "full_name_enc = NULL, dob_enc = NULL, pan_enc = NULL, mobile_enc = NULL, "
            + "report_enc = NULL, raw_enc = NULL, challenge_ref = NULL";

    public record NewRequest(String fullName, LocalDate dateOfBirth, String pan, String mobile, String noticeVersion) {
        @Override
        public String toString() {
            return "NewRequest[redacted]";
        }
    }

    public record View(UUID id, String status, boolean sampleData, Instant createdAt, Instant fetchedAt, Instant expiresAt,
                       Integer otpAttemptsLeft, String message) {}

    public record Document(View request, String fullName, LocalDate dateOfBirth, String maskedPan, String reference,
                           BureauReport report) {}

    private record Claimed(ProviderConfig config, ConsumerReportRequest request, int attempt) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ProviderConfigService providerConfigs;
    private final AdapterRegistry adapters;
    private final CredentialVault vault;
    private final AuditService audit;
    private final FieldCipher cipher;
    private final BlindIndex bidx;
    private final ObjectMapper json;
    private final Clock clock;

    public SelfReportService(JdbcTemplate jdbc, PlatformTransactionManager txm, ProviderConfigService providerConfigs,
                             AdapterRegistry adapters, CredentialVault vault, AuditService audit, FieldCipher cipher,
                             BlindIndex bidx, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.providerConfigs = providerConfigs;
        this.adapters = adapters;
        this.vault = vault;
        this.audit = audit;
        this.cipher = cipher;
        this.bidx = bidx;
        this.json = json;
        this.clock = clock;
    }

    /** True when an own-report provider is switched on for this tenant. */
    public boolean available() {
        requireConsumerTenant();
        return enabledProvider() != null;
    }

    public View start(NewRequest r) {
        TenantContext t = requireConsumerTenant();
        if (!SelfReportNotice.VERSION.equals(r.noticeVersion())) {
            throw new BusinessRuleException("NOTICE_OUTDATED", "the consent text has changed; read it again");
        }
        ProviderConfig cfg = enabledProvider();
        if (cfg == null) throw new BusinessRuleException("PROVIDER_NOT_ENABLED", "no credit bureau is connected yet");
        UUID id = UUID.randomUUID();
        String pan = r.pan().toUpperCase(Locale.ROOT);
        tx.executeWithoutResult(s -> insert(t, id, cfg, r, pan));

        var request = new ConsumerReportRequest(ConsumerReportRequest.Step.START, r.fullName(), r.dateOfBirth(), pan, r.mobile(), null, null);
        AdapterResult<ConsumerReportResult> result = call(t, cfg, request, new IdempotencyKey(id + ":start"));
        tx.executeWithoutResult(s -> {
            if (result instanceof AdapterResult.Success<ConsumerReportResult> ok && ok.normalised().challengeRef() != null) {
                // Guarded by status: the person may have pressed Delete meanwhile.
                int n = jdbc.update("UPDATE self_report SET status = 'OTP_SENT', challenge_ref = ?, otp_expires_at = ? WHERE id = ? AND status = 'STARTING'",
                        ok.normalised().challengeRef(), Timestamp.from(now().plus(OTP_TTL)), id);
                if (n == 1) audit.append("SELF_REPORT_OTP_SENT", "self_report", id, Map.of());
            } else {
                fail(id, "STARTING", failureClass(result), failureMessage(result));
            }
        });
        return get(id);
    }

    private void insert(TenantContext t, UUID id, ProviderConfig cfg, NewRequest r, String pan) {
        TenantId tid = t.tenantId();
        Instant now = now();
        // Serialises the count below, so parallel requests cannot slip past the limit.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, "self_report:" + tid);
        String panIndex = bidx.of(tid, "pan", pan);
        // Per PAN as well as per person, so several accounts cannot flood one person's phone with OTPs.
        Integer recent = jdbc.queryForObject("SELECT count(*) FROM self_report WHERE (subject = ? OR pan_bidx = ?) AND created_at > ?",
                Integer.class, t.actor(), panIndex, Timestamp.from(now.minus(1, ChronoUnit.DAYS)));
        if (recent >= MAX_REQUESTS_PER_DAY) {
            throw new BusinessRuleException("DAILY_LIMIT", "limit of " + MAX_REQUESTS_PER_DAY + " requests a day reached; try again tomorrow");
        }
        jdbc.update("""
                INSERT INTO self_report (id, tenant_id, subject, provider, status, notice_version, notice_sha256, consented_at,
                                         full_name_enc, dob_enc, pan_enc, pan_bidx, mobile_enc, created_at)
                VALUES (?, ?, ?, ?, 'STARTING', ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, tid.value(), t.actor(), cfg.provider().name(), SelfReportNotice.VERSION, SelfReportNotice.SHA256, Timestamp.from(now),
                cipher.encrypt(tid, "self_report.full_name", r.fullName()), cipher.encrypt(tid, "self_report.dob", r.dateOfBirth().toString()),
                cipher.encrypt(tid, "self_report.pan", pan), panIndex, cipher.encrypt(tid, "self_report.mobile", r.mobile()), Timestamp.from(now));
        audit.append("SELF_REPORT_CONSENTED", "self_report", id, Map.of("provider", cfg.provider().name(),
                "noticeVersion", SelfReportNotice.VERSION, "noticeSha256", SelfReportNotice.SHA256));
    }

    public View verify(UUID id, char[] otp) {
        TenantContext t = requireConsumerTenant();
        try {
            Claimed c = tx.execute(s -> claim(t, id, otp));
            if (c == null) throw new BusinessRuleException("OTP_EXPIRED", "the OTP has expired; start again");
            AdapterResult<ConsumerReportResult> result = call(t, c.config(), c.request(), new IdempotencyKey(id + ":verify:" + c.attempt()));
            tx.executeWithoutResult(s -> finish(t, id, c.attempt(), result));
            return get(id);
        } finally {
            Arrays.fill(otp, '\0');
        }
    }

    /** Takes the request to FETCHING so two parallel submits cannot both reach the bureau. Null = OTP expired. */
    private Claimed claim(TenantContext t, UUID id, char[] otp) {
        TenantId tid = t.tenantId();
        var rows = jdbc.query("SELECT * FROM self_report WHERE id = ? AND subject = ? FOR UPDATE", (rs, i) -> {
            if (!"OTP_SENT".equals(rs.getString("status"))) {
                throw new BusinessRuleException("NOT_WAITING_FOR_OTP", "this request is not waiting for an OTP");
            }
            if (!rs.getTimestamp("otp_expires_at").toInstant().isAfter(now())) return new Claimed(null, null, 0);
            ProviderConfig cfg = enabledProvider();
            if (cfg == null || !cfg.provider().name().equals(rs.getString("provider"))) {
                throw new BusinessRuleException("PROVIDER_NOT_ENABLED", "this credit bureau is no longer connected");
            }
            return new Claimed(cfg, new ConsumerReportRequest(ConsumerReportRequest.Step.VERIFY,
                    cipher.decrypt(tid, "self_report.full_name", rs.getBytes("full_name_enc")),
                    LocalDate.parse(cipher.decrypt(tid, "self_report.dob", rs.getBytes("dob_enc"))),
                    cipher.decrypt(tid, "self_report.pan", rs.getBytes("pan_enc")),
                    cipher.decrypt(tid, "self_report.mobile", rs.getBytes("mobile_enc")),
                    rs.getString("challenge_ref"), otp), rs.getInt("otp_attempts") + 1);
        }, id, t.actor());
        if (rows.isEmpty()) throw new NotFoundException("report");
        Claimed c = rows.getFirst();
        if (c.request() == null) {
            fail(id, "OTP_SENT", "OTP_EXPIRED", "the OTP expired");
            return null;
        }
        jdbc.update("UPDATE self_report SET status = 'FETCHING', otp_attempts = ? WHERE id = ?", c.attempt(), id);
        return c;
    }

    private void finish(TenantContext t, UUID id, int attempt, AdapterResult<ConsumerReportResult> result) {
        TenantId tid = t.tenantId();
        if (result instanceof AdapterResult.Success<ConsumerReportResult> ok && ok.normalised().report() != null) {
            Instant now = now();
            byte[] raw = ok.raw().bytes();
            int n = jdbc.update("""
                    UPDATE self_report SET status = 'READY', report_enc = ?, raw_enc = ?, raw_sha256 = ?, vendor_ref = ?, fetched_at = ?,
                           expires_at = ?, mobile_enc = NULL, challenge_ref = NULL
                    WHERE id = ? AND status = 'FETCHING'""",
                    cipher.encrypt(tid, "self_report.report", toJson(ok.normalised().report())),
                    raw.length == 0 ? null : cipher.encrypt(tid, "self_report.raw", Base64.getEncoder().encodeToString(raw)),
                    raw.length == 0 ? null : Hashing.sha256Hex(raw), ok.ref() == null ? null : ok.ref().value(), Timestamp.from(now),
                    Timestamp.from(now.atOffset(ZoneOffset.UTC).plusMonths(RETENTION_MONTHS).toInstant()), id);
            if (n == 1) audit.append("SELF_REPORT_FETCHED", "self_report", id, Map.of("attempt", attempt));
        } else if (result instanceof AdapterResult.Failure<ConsumerReportResult> f && f.cls() == ErrorClass.INVALID_INPUT
                && attempt < MAX_OTP_ATTEMPTS) {
            int n = jdbc.update("UPDATE self_report SET status = 'OTP_SENT' WHERE id = ? AND status = 'FETCHING'", id);
            if (n == 1) audit.append("SELF_REPORT_OTP_WRONG", "self_report", id, Map.of("attempt", attempt));
        } else {
            fail(id, "FETCHING", failureClass(result), failureMessage(result));
        }
    }

    public List<View> list() {
        TenantContext t = requireConsumerTenant();
        return tx.execute(s -> jdbc.query("""
                SELECT * FROM self_report WHERE subject = ? AND status <> 'DELETED' AND (expires_at IS NULL OR expires_at > ?)
                ORDER BY created_at DESC LIMIT 20""", (rs, i) -> view(rs), t.actor(), Timestamp.from(now())));
    }

    public View get(UUID id) {
        TenantContext t = requireConsumerTenant();
        return tx.execute(s -> jdbc.query("SELECT * FROM self_report WHERE id = ? AND subject = ?", (rs, i) -> view(rs), id, t.actor()))
                .stream().findFirst().orElseThrow(() -> new NotFoundException("report"));
    }

    /** The decrypted report. Never served after its deletion date, even if the purge job is late. */
    public Document document(UUID id, boolean download) {
        TenantContext t = requireConsumerTenant();
        TenantId tid = t.tenantId();
        return tx.execute(s -> {
            var rows = jdbc.query("SELECT * FROM self_report WHERE id = ? AND subject = ? AND status = 'READY' AND expires_at > ?",
                    (rs, i) -> new Document(view(rs), cipher.decrypt(tid, "self_report.full_name", rs.getBytes("full_name_enc")),
                            LocalDate.parse(cipher.decrypt(tid, "self_report.dob", rs.getBytes("dob_enc"))),
                            maskPan(cipher.decrypt(tid, "self_report.pan", rs.getBytes("pan_enc"))), rs.getString("vendor_ref"),
                            fromJson(cipher.decrypt(tid, "self_report.report", rs.getBytes("report_enc")))),
                    id, t.actor(), Timestamp.from(now()));
            if (rows.isEmpty()) throw new NotFoundException("report");
            audit.append(download ? "SELF_REPORT_DOWNLOADED" : "SELF_REPORT_VIEWED", "self_report", id, Map.of());
            return rows.getFirst();
        });
    }

    /** Withdraws the consent and deletes the report and personal details at once. */
    public void delete(UUID id) {
        TenantContext t = requireConsumerTenant();
        tx.executeWithoutResult(s -> {
            int n = jdbc.update("UPDATE self_report SET status = 'DELETED', withdrawn_at = ?, " + WIPE
                    + " WHERE id = ? AND subject = ? AND status <> 'DELETED'", Timestamp.from(now()), id, t.actor());
            if (n == 0) throw new NotFoundException("report");
            audit.append("SELF_REPORT_DELETED", "self_report", id, Map.of("reason", "CONSENT_WITHDRAWN"));
        });
    }

    /** Retention, for the tenant bound to this thread. Returns how many requests were wiped. */
    public int purge() {
        return tx.execute(s -> {
            Timestamp now = Timestamp.from(now());
            Timestamp dayAgo = Timestamp.from(now().minus(1, ChronoUnit.DAYS));
            List<UUID> expired = jdbc.queryForList("UPDATE self_report SET status = 'DELETED', " + WIPE
                    + " WHERE status = 'READY' AND expires_at <= ? RETURNING id", UUID.class, now);
            // Abandoned half-way: the details typed in are not needed any more.
            List<UUID> abandoned = jdbc.queryForList("UPDATE self_report SET status = 'DELETED', " + WIPE
                    + " WHERE status IN ('STARTING', 'OTP_SENT', 'FETCHING') AND created_at <= ? RETURNING id", UUID.class, dayAgo);
            jdbc.update("UPDATE self_report SET pan_bidx = NULL WHERE status IN ('FAILED', 'DELETED') AND created_at <= ? AND pan_bidx IS NOT NULL", dayAgo);
            expired.forEach(id -> audit.append("SELF_REPORT_DELETED", "self_report", id, Map.of("reason", "RETENTION_EXPIRED")));
            abandoned.forEach(id -> audit.append("SELF_REPORT_DELETED", "self_report", id, Map.of("reason", "ABANDONED")));
            return expired.size() + abandoned.size();
        });
    }

    private void fail(UUID id, String from, String cls, String message) {
        int n = jdbc.update("UPDATE self_report SET status = 'FAILED', failure_message = ?, " + WIPE + " WHERE id = ? AND status = ?", message, id, from);
        if (n == 1) audit.append("SELF_REPORT_FAILED", "self_report", id, Map.of("errorClass", cls));
    }

    private AdapterResult<ConsumerReportResult> call(TenantContext t, ProviderConfig cfg, ConsumerReportRequest request, IdempotencyKey key) {
        var adapter = (ConsumerBureauAdapter) adapters.find(cfg.provider()).orElseThrow();
        try (ResolvedCredentials creds = vault.resolve(t.tenantId(), cfg.provider(), cfg.environment(), cfg.credentialRef())) {
            return adapter.execute(t, creds, request, key);
        } catch (BusinessRuleException e) {
            return new AdapterResult.Failure<>(ErrorClass.NOT_CONFIGURED, e.code(), e.getMessage(), RawPayload.empty());
        } catch (RuntimeException e) {
            log.warn("adapter error provider={} type={}", cfg.provider(), e.getClass().getName());
            return new AdapterResult.Failure<>(ErrorClass.VENDOR_DOWN, "CVP-EXCEPTION", "adapter error", RawPayload.empty());
        }
    }

    private static String failureClass(AdapterResult<?> r) {
        return r instanceof AdapterResult.Failure<?> f ? f.cls().name() : "UNEXPECTED_RESPONSE";
    }

    /** Plain words for the person; vendor messages are written for bank staff. */
    private static String failureMessage(AdapterResult<?> r) {
        if (!(r instanceof AdapterResult.Failure<?> f)) return "The credit bureau sent an unexpected answer. Try again later.";
        return switch (f.cls()) {
            case NO_RECORD -> "The credit bureau has no record matching these details.";
            case INVALID_INPUT -> "The credit bureau did not accept these details or the OTP. Start again.";
            default -> "The credit bureau could not be reached. Try again later.";
        };
    }

    private TenantContext requireConsumerTenant() {
        TenantContext t = TenantHolder.require();
        String type = jdbc.queryForObject("SELECT bank_type FROM tenant WHERE id = ?", String.class, t.tenantId().value());
        if (!"CONSUMER".equals(type)) {
            throw new BusinessRuleException("NOT_A_CONSUMER_TENANT", "own-report download is not offered through a bank");
        }
        return t;
    }

    private ProviderConfig enabledProvider() {
        boolean production = TenantHolder.require().environment() == DeploymentEnvironment.PRODUCTION;
        return Arrays.stream(ProviderId.values())
                .filter(p -> p.kind() == ProviderId.Kind.CONSUMER_BUREAU && !(production && p.synthetic()))
                .flatMap(p -> providerConfigs.find(p).stream())
                .filter(ProviderConfig::enabled).findFirst().orElse(null);
    }

    private static View view(ResultSet rs) throws SQLException {
        String status = rs.getString("status");
        return new View(rs.getObject("id", UUID.class), status, ProviderId.valueOf(rs.getString("provider")).synthetic(),
                instant(rs, "created_at"), instant(rs, "fetched_at"), instant(rs, "expires_at"),
                "OTP_SENT".equals(status) ? MAX_OTP_ATTEMPTS - rs.getInt("otp_attempts") : null, rs.getString("failure_message"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }

    static String maskPan(String pan) {
        return "XXXXXX" + pan.substring(6);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private String toJson(BureauReport r) {
        try {
            return json.writeValueAsString(r);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialise report", e);
        }
    }

    private BureauReport fromJson(String s) {
        try {
            return json.readValue(s, BureauReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot read stored report"); // no cause: it could quote the report
        }
    }
}
