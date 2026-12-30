package com.cvp.app.web;

import com.cvp.app.cases.CheckPolicyService;
import com.cvp.core.adapter.ProviderId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The checks a bank requires for each loan type. */
@RestController
@RequestMapping("/api/v1")
public class CheckPolicyController {
    public record RequiredChecks(@NotEmpty Set<ProviderId.@NotNull Kind> requiredChecks) {}

    private final CheckPolicyService policies;

    public CheckPolicyController(CheckPolicyService policies) {
        this.policies = policies;
    }

    @GetMapping("/check-policies")
    @PreAuthorize("hasAnyRole('credit_officer','sanction_authority','bank_admin','auditor')")
    public List<CheckPolicyService.CheckPolicy> checkPolicies() {
        return policies.current();
    }

    /** Proposes the checks every new case of this loan type must have; a second bank_admin must approve. */
    @PutMapping("/admin/check-policies/{product}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize(Roles.ADMIN)
    public Map<String, Object> setCheckPolicy(@PathVariable String product, @Valid @RequestBody RequiredChecks r) {
        if (!product.matches("[A-Z][A-Z0-9_]{1,39}")) throw new IllegalArgumentException("product");
        return Map.of("approvalId", policies.propose(product, r.requiredChecks()), "status", "PENDING");
    }
}
