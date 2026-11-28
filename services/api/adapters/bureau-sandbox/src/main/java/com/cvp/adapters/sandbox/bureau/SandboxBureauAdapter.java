package com.cvp.adapters.sandbox.bureau;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.crypto.Hashing;
import com.cvp.core.port.BureauAdapter;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.BureauRequest;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * SYNTHETIC. Deterministic fixtures keyed on the PAN suffix:
 * <ul>
 *   <li>{@code ...0000F} no record</li>
 *   <li>{@code ...1111F} thin file (no score)</li>
 *   <li>{@code ...2222F} alerts: suit filed + written off</li>
 *   <li>{@code ...8888F} auth failure</li>
 *   <li>{@code ...9999F} vendor timeout</li>
 *   <li>anything else: score 300-900 derived from the PAN hash, 1-4 accounts</li>
 * </ul>
 */
public final class SandboxBureauAdapter implements BureauAdapter {

    @Override
    public ProviderId provider() {
        return ProviderId.BUREAU_SANDBOX;
    }

    @Override
    public Set<DeploymentEnvironment> supportedEnvironments() {
        return Set.of(DeploymentEnvironment.SANDBOX);
    }

    @Override
    public CredentialSchema credentialSchema() {
        return CredentialSchema.none();
    }

    @Override
    public ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials) {
        return ConnectionTestResult.ok("sandbox bureau reachable (synthetic)");
    }

    @Override
    public AdapterResult<BureauReport> execute(TenantContext tenant, ResolvedCredentials credentials,
                                               BureauRequest req, IdempotencyKey key) {
        String pan = req.pan() == null ? "" : req.pan().toUpperCase();
        VendorRef ref = new VendorRef("SBX-" + Hashing.sha256Hex(key.value()).substring(0, 12));
        if (pan.endsWith("9999F")) {
            return new AdapterResult.Failure<>(ErrorClass.VENDOR_DOWN, "SBX-TIMEOUT", "bureau timed out (synthetic)", RawPayload.empty());
        }
        if (pan.endsWith("8888F")) {
            return new AdapterResult.Failure<>(ErrorClass.AUTH, "SBX-AUTH", "member credentials rejected (synthetic)", RawPayload.empty());
        }
        if (pan.endsWith("0000F")) {
            return new AdapterResult.Failure<>(ErrorClass.NO_RECORD, "SBX-NOHIT", "no record found (synthetic)",
                    RawPayload.json("{\"synthetic\":true,\"hit\":false}"));
        }
        if (pan.endsWith("1111F")) {
            BureauReport r = new BureauReport(null, "SBX-1", true, List.of(), List.of(), List.of());
            return new AdapterResult.Success<>(r, RawPayload.json("{\"synthetic\":true,\"thin\":true}"), ref);
        }
        int seed = Integer.parseInt(Hashing.sha256Hex(pan).substring(0, 6), 16);
        int score = 300 + seed % 601;
        List<String> alerts = pan.endsWith("2222F") ? List.of("SUIT_FILED", "WRITTEN_OFF") : List.of();
        List<BureauReport.Account> accounts = new ArrayList<>();
        int n = 1 + seed % 4;
        for (int i = 0; i < n; i++) {
            boolean delinquent = score < 600 && i == 0;
            List<Integer> dpd = new ArrayList<>();
            for (int m = 0; m < 36; m++) dpd.add(delinquent && m < 6 ? 30 * (1 + m % 3) : 0);
            accounts.add(new BureauReport.Account(i % 2 == 0 ? "PSU_BANK" : "NBFC", i % 2 == 0 ? "HOME_LOAN" : "PERSONAL_LOAN",
                    BigDecimal.valueOf(100_000L * (i + 1)), BigDecimal.valueOf(40_000L * (i + 1)),
                    delinquent ? BigDecimal.valueOf(12_000) : BigDecimal.ZERO, LocalDate.of(2020 + i, 1 + i, 1), true, dpd));
        }
        List<BureauReport.Enquiry> enquiries = List.of(new BureauReport.Enquiry(LocalDate.of(2026, 6, 1), "NBFC", "PERSONAL_LOAN", BigDecimal.valueOf(50_000)));
        BureauReport report = new BureauReport(score, "SBX-1", false, accounts, enquiries, alerts);
        return new AdapterResult.Success<>(report, RawPayload.json("{\"synthetic\":true,\"score\":" + score + "}"), ref);
    }
}
