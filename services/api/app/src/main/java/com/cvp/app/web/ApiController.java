package com.cvp.app.web;

import com.cvp.app.applicant.ApplicantService;
import com.cvp.app.approvals.ApprovalService;
import com.cvp.app.decision.DecisionService;
import com.cvp.core.decision.RecommendationEngine;
import com.cvp.app.audit.AuditService;
import com.cvp.app.cases.CaseService;
import com.cvp.app.checks.CheckRunner;
import com.cvp.app.consent.ConsentService;
import com.cvp.app.providers.ProviderConfigService;
import com.cvp.app.providers.ProviderSetupService;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.consent.ConsentPurpose;
import com.cvp.core.consent.ConsentRecord;
import com.cvp.core.tenancy.DeploymentEnvironment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ApiController {

    public record CreateApplicant(@NotBlank @Size(max = 200) String fullName, LocalDate dateOfBirth,
                                  @Pattern(regexp = "M|F|T") String gender,
                                  @Pattern(regexp = "[A-Za-z]{5}[0-9]{4}[A-Za-z]") String pan,
                                  @Pattern(regexp = "[6-9][0-9]{9}") String mobile, @Size(max = 500) String address) {}

    public record CreateConsent(@NotEmpty Set<ConsentPurpose> purposes, @NotEmpty Set<ProviderId.Kind> dataSources,
                                @NotBlank String noticeVersion, @NotBlank @Size(max = 8) String language,
                                @NotNull ConsentRecord.Channel channel, @NotNull Instant validUntil,
                                @NotBlank @Pattern(regexp = "[0-9a-fA-F]{64}") String artefactSha256) {}

    public record Withdraw(@NotBlank @Size(max = 200) String reason) {}

    public record OpenCase(@NotNull UUID applicantId, @NotBlank String product, @NotEmpty List<@Valid Check> checks) {
        public record Check(@NotNull ProviderId.Kind kind, @NotNull ProviderId provider, @NotNull ConsentPurpose purpose, boolean mandatory) {}
    }

    public record ProviderSetting(@NotNull DeploymentEnvironment environment, boolean enabled) {}

    public record ProviderCredentials(@NotNull DeploymentEnvironment environment, @NotEmpty @Size(max = 20) Map<String, String> values) {
        @Override
        public String toString() {
            return "ProviderCredentials[" + environment + ", redacted]";
        }
    }

    public record Created(UUID id) {}

    public record AadhaarOtpRequest(@NotBlank @Pattern(regexp = "[2-9][0-9]{11}") String aadhaarNumber) {
        @Override
        public String toString() {
            return "AadhaarOtpRequest[redacted]";
        }
    }

    public record AadhaarOtpVerify(@NotBlank @Pattern(regexp = "[2-9][0-9]{11}") String aadhaarNumber,
                                   @NotBlank @Pattern(regexp = "[0-9]{6}") String otp) {
        @Override
        public String toString() {
            return "AadhaarOtpVerify[redacted]";
        }
    }

    public record ProposeDecision(@NotNull RecommendationEngine.Outcome outcome, List<@Pattern(regexp = "[A-Z0-9_]{1,40}") String> reasonCodes,
                                  @Size(max = 2000) String notes) {}

    public record ApprovalNote(@Size(max = 500) String note) {}

    private final ApplicantService applicants;
    private final ConsentService consents;
    private final CaseService cases;
    private final CheckRunner checks;
    private final ProviderConfigService providers;
    private final AuditService audit;
    private final ApprovalService approvals;
    private final DecisionService decisions;
    private final ProviderSetupService setup;

    public ApiController(ApplicantService applicants, ConsentService consents, CaseService cases, CheckRunner checks,
                         ProviderConfigService providers, AuditService audit, ApprovalService approvals, DecisionService decisions,
                         ProviderSetupService setup) {
        this.setup = setup;
        this.approvals = approvals;
        this.decisions = decisions;
        this.applicants = applicants;
        this.consents = consents;
        this.cases = cases;
        this.checks = checks;
        this.providers = providers;
        this.audit = audit;
    }

    @PostMapping("/applicants")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.OFFICER)
    public Created createApplicant(@Valid @RequestBody CreateApplicant a) {
        return new Created(applicants.create(new ApplicantService.NewApplicant(a.fullName(), a.dateOfBirth(), a.gender(), a.pan(), a.mobile(), a.address())));
    }

    @GetMapping("/applicants/{id}")
    @PreAuthorize(Roles.OFFICER_OR_AUDITOR)
    public ApplicantService.Applicant getApplicant(@PathVariable UUID id, @RequestParam(defaultValue = "CASE_REVIEW") String reason) {
        return applicants.get(id, reason.replaceAll("[^A-Z_]", ""));
    }

    @PostMapping("/applicants/{id}/consents")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.OFFICER)
    public Created recordConsent(@PathVariable UUID id, @Valid @RequestBody CreateConsent c) {
        return new Created(consents.record(id, new ConsentService.NewConsent(c.purposes(), c.dataSources(), c.noticeVersion(),
                c.language(), c.channel(), c.validUntil(), c.artefactSha256())));
    }

    @PostMapping("/consents/{id}/withdraw")
    @PreAuthorize(Roles.OFFICER)
    public Map<String, Integer> withdraw(@PathVariable UUID id, @Valid @RequestBody Withdraw w) {
        return Map.of("checksCancelled", consents.withdraw(id, w.reason()));
    }

    @PostMapping("/cases")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.OFFICER)
    public Created openCase(@Valid @RequestBody OpenCase c) {
        return new Created(cases.open(c.applicantId(), c.product(), c.checks().stream()
                .map(k -> new CaseService.PlannedCheck(k.kind(), k.provider(), k.purpose(), k.mandatory())).toList()));
    }

    @GetMapping("/cases/{id}")
    @PreAuthorize(Roles.OFFICER_OR_AUDITOR)
    public CaseService.CaseView getCase(@PathVariable UUID id) {
        return cases.get(id);
    }

    @PostMapping("/cases/{caseId}/checks/{checkId}/run")
    @PreAuthorize(Roles.OFFICER)
    public CheckRunner.RunOutcome runCheck(@PathVariable UUID caseId, @PathVariable UUID checkId) {
        return checks.run(caseId, checkId);
    }

    /** Moves an Account Aggregator check forward: asks whether the applicant approved and fetches the data. */
    @PostMapping("/cases/{caseId}/checks/{checkId}/refresh")
    @PreAuthorize(Roles.OFFICER)
    public CheckRunner.RunOutcome refreshCheck(@PathVariable UUID caseId, @PathVariable UUID checkId) {
        return checks.refresh(caseId, checkId);
    }

    @GetMapping(value = "/cases/{caseId}/checks/{checkId}/result", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Roles.OFFICER_OR_AUDITOR)
    public String checkResult(@PathVariable UUID caseId, @PathVariable UUID checkId) {
        return checks.result(caseId, checkId);
    }

    @GetMapping("/admin/providers")
    @PreAuthorize(Roles.ADMIN)
    public List<ProviderSetupService.ProviderView> listProviders() {
        return setup.list();
    }

    /** Write-only: the response carries a fingerprint, never the values. */
    @PutMapping("/admin/providers/{provider}/credentials")
    @PreAuthorize(Roles.ADMIN)
    public ProviderSetupService.Credential saveCredentials(@PathVariable ProviderId provider, @Valid @RequestBody ProviderCredentials c) {
        return setup.save(provider, c.environment(), c.values());
    }

    @PostMapping("/admin/providers/{provider}/test")
    @PreAuthorize(Roles.ADMIN)
    public ConnectionTestResult testProvider(@PathVariable ProviderId provider) {
        return setup.test(provider);
    }

    /** Proposes a change; a second bank_admin must approve it (maker-checker). */
    @PutMapping("/admin/providers/{provider}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize(Roles.ADMIN)
    public Map<String, Object> configureProvider(@PathVariable ProviderId provider, @Valid @RequestBody ProviderSetting s) {
        return Map.of("approvalId", providers.propose(provider, s.environment(), s.enabled()), "status", "PENDING");
    }

    @PostMapping("/cases/{caseId}/checks/{checkId}/aadhaar/otp")
    @PreAuthorize(Roles.OFFICER)
    public CheckRunner.RunOutcome aadhaarOtp(@PathVariable UUID caseId, @PathVariable UUID checkId, @Valid @RequestBody AadhaarOtpRequest r) {
        return checks.run(caseId, checkId, new CheckRunner.AadhaarInput(r.aadhaarNumber().toCharArray(), null));
    }

    @PostMapping("/cases/{caseId}/checks/{checkId}/aadhaar/verify")
    @PreAuthorize(Roles.OFFICER)
    public CheckRunner.RunOutcome aadhaarVerify(@PathVariable UUID caseId, @PathVariable UUID checkId, @Valid @RequestBody AadhaarOtpVerify r) {
        return checks.run(caseId, checkId, new CheckRunner.AadhaarInput(r.aadhaarNumber().toCharArray(), r.otp().toCharArray()));
    }

    @GetMapping("/cases/{id}/recommendation")
    @PreAuthorize(Roles.OFFICER_OR_AUDITOR)
    public RecommendationEngine.Recommendation recommendation(@PathVariable UUID id) {
        return decisions.recommend(id);
    }

    @PostMapping("/cases/{id}/decision")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize(Roles.OFFICER)
    public Map<String, Object> proposeDecision(@PathVariable UUID id, @Valid @RequestBody ProposeDecision d) {
        return Map.of("approvalId", decisions.propose(id, d.outcome(), d.reasonCodes(), d.notes()), "status", "PENDING");
    }

    @GetMapping("/approvals")
    @PreAuthorize("hasAnyRole('bank_admin','sanction_authority','auditor')")
    public List<ApprovalService.ApprovalView> approvals(@RequestParam(defaultValue = "PENDING") String status) {
        return approvals.list(status.replaceAll("[^A-Z]", ""));
    }

    @PostMapping("/approvals/{id}/approve")
    @PreAuthorize("hasAnyRole('bank_admin','sanction_authority')")
    public Map<String, String> approve(@PathVariable UUID id, @Valid @RequestBody ApprovalNote n) {
        return done(approvals.approve(id, n.note()));
    }

    @PostMapping("/approvals/{id}/reject")
    @PreAuthorize("hasAnyRole('bank_admin','sanction_authority')")
    public Map<String, String> reject(@PathVariable UUID id, @Valid @RequestBody ApprovalNote n) {
        return done(approvals.reject(id, n.note()));
    }

    /** Runs after the expiry is committed, so the error does not undo it. */
    private static Map<String, String> done(String status) {
        if ("EXPIRED".equals(status)) {
            throw new BusinessRuleException("APPROVAL_EXPIRED", "this request expired and nothing was changed; it must be proposed again");
        }
        return Map.of("status", "DONE");
    }

    @GetMapping("/audit/verify")
    @PreAuthorize(Roles.AUDITOR)
    public AuditService.VerifyResult verifyAudit() {
        return audit.verify();
    }
}
