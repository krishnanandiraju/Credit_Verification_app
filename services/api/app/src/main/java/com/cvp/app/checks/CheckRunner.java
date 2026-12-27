package com.cvp.app.checks;

import com.cvp.app.applicant.ApplicantService;
import com.cvp.app.audit.AuditService;
import com.cvp.app.cases.CaseService;
import com.cvp.app.consent.ConsentService;
import com.cvp.app.providers.AdapterRegistry;
import com.cvp.app.providers.CredentialVault;
import com.cvp.app.providers.ProviderConfigService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.ExternalCheckAdapter;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.consent.ConsentGate;
import com.cvp.core.consent.ConsentPurpose;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.crypto.Hashing;
import com.cvp.core.port.AaConsentRequest;
import com.cvp.core.port.AaResult;
import com.cvp.core.port.AadhaarRequest;
import com.cvp.core.port.AccountAggregatorFiu;
import com.cvp.core.port.AadhaarResult;
import com.cvp.core.port.Address;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.port.KycRequest;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs one check through every hard gate, then calls the adapter outside any DB transaction:
 * <ol>
 *   <li>tx1: lock check, enforce state, consent, provider enablement and environment rules; record attempt</li>
 *   <li>vendor call with per-call credentials (wiped after)</li>
 *   <li>tx2: store encrypted result + raw payload hash, audit, re-evaluate case</li>
 * </ol>
 * A bureau call whose outcome is unknown (timeout after send) is never auto-retried: a duplicate
 * hard enquiry hurts the borrower's score.
 */
@Service
public class CheckRunner {
    private static final Logger log = LoggerFactory.getLogger(CheckRunner.class);

    public record RunOutcome(UUID checkId, String status, String errorClass, String message, String actionUrl) {
        RunOutcome(UUID checkId, String status, String errorClass, String message) {
            this(checkId, status, errorClass, message, null);
        }
    }

    /** Live input for interactive checks. The Aadhaar number is used for this call only and never stored. */
    public record AadhaarInput(char[] aadhaarNumber, char[] otp) {
        @Override
        public String toString() {
            return "AadhaarInput[redacted]";
        }
    }

    static final int MAX_ATTEMPTS = 5;

    private record Prepared(UUID checkId, UUID caseId, UUID applicantId, ProviderId provider, DeploymentEnvironment env, String credentialRef,
                            Object request, IdempotencyKey key, UUID attemptId, BusinessRuleException denial) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ConsentService consents;
    private final ProviderConfigService providerConfigs;
    private final AdapterRegistry adapters;
    private final CredentialVault vault;
    private final ApplicantService applicants;
    private final CaseService cases;
    private final AuditService audit;
    private final FieldCipher cipher;
    private final ObjectMapper json;
    private final Clock clock;

    public CheckRunner(JdbcTemplate jdbc, PlatformTransactionManager txm, ConsentService consents, ProviderConfigService providerConfigs,
                       AdapterRegistry adapters, CredentialVault vault, ApplicantService applicants, CaseService cases,
                       AuditService audit, FieldCipher cipher, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.consents = consents;
        this.providerConfigs = providerConfigs;
        this.adapters = adapters;
        this.vault = vault;
        this.applicants = applicants;
        this.cases = cases;
        this.audit = audit;
        this.cipher = cipher;
        this.json = json;
        this.clock = clock;
    }

    public RunOutcome run(UUID caseId, UUID checkId) {
        return run(caseId, checkId, null);
    }

    public RunOutcome run(UUID caseId, UUID checkId, AadhaarInput input) {
        TenantContext t = TenantHolder.require();
        Prepared p = tx.execute(s -> prepare(t, caseId, checkId, input));
        if (p.denial() != null) throw p.denial(); // audit of the refusal is already committed

        @SuppressWarnings("unchecked")
        ExternalCheckAdapter<Object, Object> adapter = (ExternalCheckAdapter<Object, Object>) adapters.find(p.provider()).orElseThrow();
        long start = System.nanoTime();
        AdapterResult<Object> result;
        try (ResolvedCredentials creds = vault.resolve(t.tenantId(), p.provider(), p.env(), p.credentialRef())) {
            result = adapter.execute(t, creds, p.request(), p.key());
        } catch (BusinessRuleException e) {
            result = new AdapterResult.Failure<>(ErrorClass.NOT_CONFIGURED, e.code(), e.getMessage(), RawPayload.empty());
        } catch (RuntimeException e) {
            log.warn("adapter error provider={} type={}", p.provider(), e.getClass().getName());
            result = new AdapterResult.Failure<>(ErrorClass.VENDOR_DOWN, "CVP-EXCEPTION", "adapter error", RawPayload.empty());
        }
        if (input != null) {
            if (input.aadhaarNumber() != null) java.util.Arrays.fill(input.aadhaarNumber(), '\0');
            if (input.otp() != null) java.util.Arrays.fill(input.otp(), '\0');
        }
        int latencyMs = (int) ((System.nanoTime() - start) / 1_000_000);
        AdapterResult<Object> r = result;
        return tx.execute(s -> complete(p, r, latencyMs));
    }

    private record PollPrepared(Prepared base, String vendorRef) {}

    /**
     * Continues an Account Aggregator check. Consent and provider rules are checked again, because the
     * applicant may have withdrawn since the request was sent.
     */
    public RunOutcome refresh(UUID caseId, UUID checkId) {
        TenantContext t = TenantHolder.require();
        PollPrepared p = tx.execute(s -> preparePoll(t, caseId, checkId));
        if (p.base().denial() != null) throw p.base().denial();
        AccountAggregatorFiu adapter = (AccountAggregatorFiu) adapters.find(p.base().provider()).orElseThrow();
        long start = System.nanoTime();
        AdapterResult<AaResult> result;
        try (ResolvedCredentials creds = vault.resolve(t.tenantId(), p.base().provider(), p.base().env(), p.base().credentialRef())) {
            result = adapter.poll(t, creds, new VendorRef(p.vendorRef()), (AaConsentRequest) p.base().request());
        } catch (BusinessRuleException e) {
            result = new AdapterResult.Failure<>(ErrorClass.AUTH, e.code(), e.getMessage(), RawPayload.empty());
        } catch (RuntimeException e) {
            log.warn("adapter error provider={} type={}", p.base().provider(), e.getClass().getName());
            result = new AdapterResult.Failure<>(ErrorClass.VENDOR_DOWN, "CVP-EXCEPTION", "adapter error", RawPayload.empty());
        }
        int latencyMs = (int) ((System.nanoTime() - start) / 1_000_000);
        if (result instanceof AdapterResult.Failure<AaResult> f && Set.of(ErrorClass.VENDOR_DOWN, ErrorClass.AUTH, ErrorClass.NOT_CONFIGURED).contains(f.cls())) {
            // Our side or the network: the applicant's approval is still good, so keep waiting.
            tx.executeWithoutResult(s -> jdbc.update("UPDATE verification_check SET last_error_class = ?, last_error_msg = ?, poll_lease_until = NULL, "
                    + "updated_at = now() WHERE id = ? AND status = 'REQUESTED'", f.cls().name(), f.safeMessage(), checkId));
            return new RunOutcome(checkId, "REQUESTED", f.cls().name(), f.safeMessage());
        }
        @SuppressWarnings("unchecked")
        AdapterResult<Object> r = (AdapterResult<Object>) (AdapterResult<?>) result;
        return tx.execute(s -> complete(p.base(), r, latencyMs));
    }

    private PollPrepared preparePoll(TenantContext t, UUID caseId, UUID checkId) {
        var rows = jdbc.queryForList("""
                SELECT vc.kind, vc.provider, vc.purpose, vc.status, vc.vendor_ref, vc.poll_lease_until, k.applicant_id, a.id AS attempt_id, a.started_at
                FROM verification_check vc JOIN verification_case k ON k.id = vc.case_id
                JOIN check_attempt a ON a.check_id = vc.id
                WHERE vc.id = ? AND vc.case_id = ? ORDER BY a.started_at DESC LIMIT 1 FOR UPDATE OF vc""", checkId, caseId);
        if (rows.isEmpty()) throw new NotFoundException("check in progress");
        Map<String, Object> row = rows.getFirst();
        ProviderId provider = ProviderId.valueOf((String) row.get("provider"));
        String ref = (String) row.get("vendor_ref");
        if (provider.kind() != ProviderId.Kind.ACCOUNT_AGGREGATOR || !"REQUESTED".equals(row.get("status")) || ref == null) {
            throw new BusinessRuleException("NOTHING_TO_REFRESH", "this check is not waiting for an answer");
        }
        Instant now = clock.instant();
        Timestamp lease = (Timestamp) row.get("poll_lease_until");
        if (lease != null && now.isBefore(lease.toInstant())) throw new BusinessRuleException("REFRESH_IN_PROGRESS", "a refresh is already running");
        UUID applicantId = (UUID) row.get("applicant_id");
        ConsentPurpose purpose = ConsentPurpose.valueOf((String) row.get("purpose"));
        if (ConsentGate.checkAny(consents.forApplicant(applicantId), t.tenantId(), applicantId, provider.kind(), purpose, now)
                instanceof ConsentGate.Decision.Denied d) {
            return new PollPrepared(deny(checkId, provider, "CONSENT_" + d.reason().name(), "no valid consent: " + d.reason()), null);
        }
        var cfg = providerConfigs.find(provider).filter(c -> c.enabled());
        if (cfg.isEmpty()) return new PollPrepared(deny(checkId, provider, "PROVIDER_NOT_ENABLED", provider + " is not enabled for this bank"), null);
        if (!ProviderConfigService.environmentAllowed(t.environment(), provider, cfg.get().environment())) {
            return new PollPrepared(deny(checkId, provider, "ENVIRONMENT_MISMATCH", "the provider environment does not match this bank"), null);
        }
        // Longer than three vendor calls at the full timeout.
        jdbc.update("UPDATE verification_check SET poll_lease_until = ? WHERE id = ?", Timestamp.from(now.plusSeconds(120)), checkId);
        // Same dates as the original request: the applicant approved exactly that range.
        AaConsentRequest request = aaRequest(applicantId, ((Timestamp) row.get("started_at")).toInstant());
        return new PollPrepared(new Prepared(checkId, caseId, applicantId, provider, cfg.get().environment(), cfg.get().credentialRef(), request,
                null, (UUID) row.get("attempt_id"), null), ref);
    }

    private AaConsentRequest aaRequest(UUID applicantId, Instant requestedAt) {
        var a = applicants.get(applicantId, "CHECK_EXECUTION");
        if (a.mobile() == null) throw new BusinessRuleException("MOBILE_MISSING", "applicant has no mobile number");
        LocalDate to = requestedAt.atZone(ZoneOffset.UTC).toLocalDate();
        return new AaConsentRequest(a.mobile(), List.of("DEPOSIT"), to.minusMonths(12), to, "105", "ONETIME");
    }

    private Prepared prepare(TenantContext t, UUID caseId, UUID checkId, AadhaarInput input) {
        var rows = jdbc.queryForList("""
                SELECT vc.kind, vc.provider, vc.purpose, vc.status, vc.attempts, vc.vendor_ref, k.applicant_id
                FROM verification_check vc JOIN verification_case k ON k.id = vc.case_id
                WHERE vc.id = ? AND vc.case_id = ? FOR UPDATE OF vc""", checkId, caseId);
        if (rows.isEmpty()) throw new NotFoundException("check");
        Map<String, Object> row = rows.getFirst();
        ProviderId.Kind kind = ProviderId.Kind.valueOf((String) row.get("kind"));
        ProviderId provider = ProviderId.valueOf((String) row.get("provider"));
        ConsentPurpose purpose = ConsentPurpose.valueOf((String) row.get("purpose"));
        String status = (String) row.get("status");
        UUID applicantId = (UUID) row.get("applicant_id");
        int attempts = ((Number) row.get("attempts")).intValue();

        switch (status) {
            case "PENDING", "FAILED_RETRYABLE" -> { }
            case "OUTCOME_UNKNOWN" -> { return deny(checkId, provider, "OUTCOME_UNKNOWN",
                    "previous attempt may have reached the vendor; reconcile before re-pulling"); }
            case "SUCCEEDED", "FAILED_FINAL" -> throw new BusinessRuleException("CHECK_COMPLETED", "check already completed");
            case "CANCELLED" -> throw new BusinessRuleException("CHECK_CANCELLED", "check was cancelled");
            default -> throw new BusinessRuleException("CHECK_IN_FLIGHT", "check is " + status);
        }

        if (attempts >= MAX_ATTEMPTS) {
            jdbc.update("UPDATE verification_check SET status = 'FAILED_FINAL', last_error_class = 'FINAL', "
                    + "last_error_msg = 'maximum attempts reached', completed_at = now(), updated_at = now() WHERE id = ?", checkId);
            audit.append("CHECK_MAX_ATTEMPTS", "check", checkId, Map.of("provider", provider.name(), "attempts", attempts));
            cases.reevaluate(caseId, true);
            return new Prepared(checkId, caseId, applicantId, provider, null, null, null, null, null,
                    new BusinessRuleException("MAX_ATTEMPTS", "maximum attempts reached"));
        }

        var decision = ConsentGate.checkAny(consents.forApplicant(applicantId), t.tenantId(), applicantId, kind, purpose, clock.instant());
        if (decision instanceof ConsentGate.Decision.Denied d) {
            return deny(checkId, provider, "CONSENT_" + d.reason().name(), "no valid consent for " + kind + "/" + purpose + ": " + d.reason());
        }
        UUID consentId = ((ConsentGate.Decision.Allowed) decision).consent().id();

        var cfg = providerConfigs.find(provider).filter(c -> c.enabled());
        if (cfg.isEmpty()) return deny(checkId, provider, "PROVIDER_NOT_ENABLED", provider + " is not enabled for this bank");
        if (provider.synthetic() && t.environment() == DeploymentEnvironment.PRODUCTION) {
            return deny(checkId, provider, "SYNTHETIC_IN_PRODUCTION", "synthetic provider refused for production tenant");
        }
        var adapter = adapters.find(provider).orElseThrow();
        if (!adapter.supportedEnvironments().contains(cfg.get().environment())) {
            return deny(checkId, provider, "ENVIRONMENT_UNSUPPORTED", provider + " does not support " + cfg.get().environment());
        }

        if (!ProviderConfigService.environmentAllowed(t.environment(), provider, cfg.get().environment())) {
            return deny(checkId, provider, "ENVIRONMENT_MISMATCH", "the provider environment does not match this bank");
        }

        Instant startedAt = clock.instant();
        Object request = buildRequest(kind, purpose, applicantId, input, (String) row.get("vendor_ref"), startedAt);
        int attemptNo = attempts + 1;
        IdempotencyKey key = new IdempotencyKey(checkId + ":" + attemptNo);
        UUID attemptId = UUID.randomUUID();
        jdbc.update("INSERT INTO check_attempt (id, tenant_id, check_id, idempotency_key, started_at) VALUES (?, ?, ?, ?, ?)",
                attemptId, t.tenantId().value(), checkId, key.value(), Timestamp.from(startedAt));
        jdbc.update("UPDATE verification_check SET status = 'REQUESTED', attempts = ?, consent_id = ?, updated_at = now() WHERE id = ?",
                attemptNo, consentId, checkId);
        audit.append("CHECK_REQUESTED", "check", checkId, Map.of("provider", provider.name(), "attempt", attemptNo,
                "consentId", consentId));
        cases.reevaluate(caseId, true);
        return new Prepared(checkId, caseId, applicantId, provider, cfg.get().environment(), cfg.get().credentialRef(), request, key, attemptId, null);
    }

    private Prepared deny(UUID checkId, ProviderId provider, String code, String message) {
        audit.append("CHECK_BLOCKED", "check", checkId, Map.of("provider", provider.name(), "code", code));
        return new Prepared(checkId, null, null, provider, null, null, null, null, null, new BusinessRuleException(code, message));
    }

    private Object buildRequest(ProviderId.Kind kind, ConsentPurpose purpose, UUID applicantId, AadhaarInput input, String vendorRef,
                                Instant startedAt) {
        if (kind == ProviderId.Kind.AADHAAR) {
            if (input == null || input.aadhaarNumber() == null) {
                throw new BusinessRuleException("AADHAAR_INPUT_REQUIRED", "use the Aadhaar OTP endpoints for this check");
            }
            if (input.otp() == null) {
                return new AadhaarRequest(input.aadhaarNumber(), AadhaarRequest.AuthType.OTP_REQUEST, null, null, applicantId.toString());
            }
            if (vendorRef == null) throw new BusinessRuleException("OTP_NOT_REQUESTED", "request an OTP first");
            return new AadhaarRequest(input.aadhaarNumber(), AadhaarRequest.AuthType.OTP_VERIFY, vendorRef, input.otp(), applicantId.toString());
        }
        if (input != null) throw new BusinessRuleException("INPUT_NOT_EXPECTED", kind + " checks take no live input");
        if (kind == ProviderId.Kind.ACCOUNT_AGGREGATOR) return aaRequest(applicantId, startedAt);
        var a = applicants.get(applicantId, "CHECK_EXECUTION");
        return switch (kind) {
            case BUREAU -> new BureauRequest(a.fullName(), a.dateOfBirth(), a.gender(), a.pan(), a.mobile(),
                    a.address() == null ? List.of() : List.of(new Address(a.address(), null, null, null, null, "RESIDENCE")),
                    "CREDIT_APPRAISAL".equals(purpose.name()) ? "NEW_LOAN" : purpose.name(), null, null, BureauRequest.EnquiryType.HARD);
            case KYC -> {
                if (a.pan() == null) throw new BusinessRuleException("PAN_MISSING", "applicant has no PAN");
                yield new KycRequest(KycRequest.DocType.PAN, a.pan(), a.fullName(), a.dateOfBirth());
            }
            default -> throw new BusinessRuleException("KIND_NOT_RUNNABLE", kind + " checks use their own interactive flow (not built yet)");
        };
    }

    private RunOutcome complete(Prepared p, AdapterResult<Object> r, int latencyMs) {
        TenantContext t = TenantHolder.require();
        Instant now = clock.instant();
        String current = jdbc.queryForObject("SELECT status FROM verification_check WHERE id = ? FOR UPDATE", String.class, p.checkId());
        if ("CANCELLED".equals(current)) {
            // Consent was withdrawn while the provider was answering: drop the data.
            audit.append("CHECK_RESULT_DISCARDED", "check", p.checkId(), Map.of("provider", p.provider().name()));
            return new RunOutcome(p.checkId(), current, "CONSENT", "consent withdrawn");
        }
        String status;
        String actionUrl = null;
        String errorClass = null;
        String message = null;
        String vendorRef = null;
        byte[] resultEnc = null;
        RawPayload raw = RawPayload.empty();
        switch (r) {
            case AdapterResult.Success<Object> s when s.normalised() instanceof AadhaarResult ar && !ar.authenticated() -> {
                status = "PENDING"; // OTP sent; waiting for the applicant's OTP
                vendorRef = ar.otpTxnId();
                message = "OTP sent";
            }
            case AdapterResult.Success<Object> s -> {
                status = "SUCCEEDED";
                vendorRef = s.ref() == null ? null : s.ref().value();
                resultEnc = cipher.encrypt(t.tenantId(), "check.result", toJson(s.normalised()));
                raw = s.raw();
                if (s.normalised() instanceof AadhaarResult ar) {
                    // ADR-0005: keep last 4 + AUA/KUA reference only.
                    String masked = ar.maskedNumber();
                    jdbc.update("UPDATE applicant SET aadhaar_last4 = ?, aadhaar_ref = ? WHERE id = ?",
                            masked.substring(masked.length() - 4), ar.authRef(), p.applicantId());
                }
            }
            case AdapterResult.Pending<Object> pend -> {
                status = "REQUESTED";
                vendorRef = pend.ref().value();
                actionUrl = pend.actionUrl();
                message = actionUrl == null ? "waiting for the applicant or the bank" : "waiting for the applicant to approve";
            }
            case AdapterResult.Failure<Object> f -> {
                errorClass = f.cls().name();
                message = f.safeMessage();
                raw = f.raw();
                status = switch (f.cls()) {
                    case RETRYABLE -> "FAILED_RETRYABLE";
                    case VENDOR_DOWN -> p.provider().kind() == ProviderId.Kind.BUREAU ? "OUTCOME_UNKNOWN" : "FAILED_RETRYABLE";
                    case NOT_CONFIGURED, AUTH -> "FAILED_RETRYABLE"; // fixable by bank admin, nothing reached the vendor
                    case NO_RECORD, INVALID_INPUT, CONSENT, FINAL -> "FAILED_FINAL";
                };
            }
        }
        byte[] rawBytes = raw.bytes();
        String rawSha = rawBytes.length == 0 ? null : Hashing.sha256Hex(rawBytes);
        // Aadhaar raw responses can carry identity data beyond what ADR-0005 allows: keep the hash only.
        byte[] rawEnc = rawBytes.length == 0 || p.provider().kind() == ProviderId.Kind.AADHAAR ? null
                : cipher.encrypt(t.tenantId(), "check.raw", Base64.getEncoder().encodeToString(rawBytes));
        jdbc.update("""
                UPDATE verification_check SET status = ?, last_error_class = ?, last_error_msg = ?, vendor_ref = COALESCE(?, vendor_ref),
                       result_enc = COALESCE(?, result_enc), raw_enc = COALESCE(?, raw_enc), raw_sha256 = COALESCE(?, raw_sha256),
                       action_url = COALESCE(?, action_url), poll_lease_until = NULL,
                       completed_at = CASE WHEN ? IN ('SUCCEEDED', 'FAILED_FINAL') THEN ? ELSE completed_at END, updated_at = now()
                WHERE id = ?""", status, errorClass, message, vendorRef, resultEnc, rawEnc, rawSha, actionUrl, status, Timestamp.from(now), p.checkId());
        jdbc.update("UPDATE check_attempt SET finished_at = ?, outcome = ?, latency_ms = ? WHERE id = ?",
                Timestamp.from(now), status, latencyMs, p.attemptId());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("provider", p.provider().name());
        details.put("outcome", status);
        details.put("errorClass", errorClass);
        details.put("rawSha256", rawSha);
        details.put("latencyMs", latencyMs);
        audit.append("CHECK_COMPLETED", "check", p.checkId(), details);
        cases.reevaluate(p.caseId(), true);
        return new RunOutcome(p.checkId(), status, errorClass, message, actionUrl);
    }

    /** Decrypts the normalised result (auditing the read). */
    public String result(UUID caseId, UUID checkId) {
        TenantContext t = TenantHolder.require();
        return tx.execute(s -> {
            var rows = jdbc.query("SELECT result_enc FROM verification_check WHERE id = ? AND case_id = ?",
                    (rs, i) -> rs.getBytes(1), checkId, caseId);
            if (rows.isEmpty() || rows.getFirst() == null) throw new NotFoundException("check result");
            audit.append("CHECK_RESULT_VIEWED", "check", checkId, Map.of());
            return cipher.decrypt(t.tenantId(), "check.result", rows.getFirst());
        });
    }

    private String toJson(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialise result", e);
        }
    }
}
