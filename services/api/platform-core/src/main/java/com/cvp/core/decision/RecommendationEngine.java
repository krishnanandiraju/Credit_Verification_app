package com.cvp.core.decision;

import com.cvp.core.adapter.ProviderId;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.KycResult;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns check results into a RECOMMENDATION. A bank user always makes the decision (RBI bars
 * outsourcing the sanction decision). Thresholds are placeholder defaults [A], to be made
 * configurable per bank product policy.
 */
public final class RecommendationEngine {

    public enum Outcome { APPROVE, REFER, REJECT }

    public record Policy(int minScore, int nameMatchMin, int dpdRejectDays, int dpdReferDays, int lookbackMonths) {
        public static Policy defaults() {
            return new Policy(650, 70, 90, 30, 12);
        }
    }

    /** One check's terminal state; result is a BureauReport or KycResult when the check succeeded. */
    public record CheckInput(ProviderId.Kind kind, boolean mandatory, String status, String errorClass, Object result) {}

    public record Recommendation(Outcome outcome, List<String> reasons) {
        public Recommendation {
            reasons = List.copyOf(reasons);
        }
    }

    private RecommendationEngine() {}

    public static Recommendation recommend(List<CheckInput> checks, Policy p) {
        List<String> reject = new ArrayList<>();
        List<String> refer = new ArrayList<>();
        for (CheckInput c : checks) {
            if (!"SUCCEEDED".equals(c.status())) {
                if (c.mandatory()) {
                    if ("NO_RECORD".equals(c.errorClass()) && c.kind() == ProviderId.Kind.BUREAU) refer.add("BUREAU_NO_HIT");
                    else refer.add(c.kind() + "_NOT_COMPLETED");
                }
                continue;
            }
            switch (c.result()) {
                case BureauReport b -> bureau(b, p, reject, refer);
                case KycResult k -> {
                    if (!k.valid()) reject.add("KYC_DOCUMENT_INVALID");
                    else {
                        if (k.nameMatchScore() < p.nameMatchMin()) refer.add("KYC_NAME_MISMATCH");
                        if ("INOPERATIVE".equalsIgnoreCase(k.status())) refer.add("PAN_INOPERATIVE");
                        if (Boolean.FALSE.equals(k.dobMatch())) refer.add("KYC_DOB_MISMATCH");
                        if (k.event() != null) refer.add("PAN_MARKED_" + k.event());
                    }
                }
                case null, default -> { }
            }
        }
        if (!reject.isEmpty()) {
            List<String> all = new ArrayList<>(reject);
            all.addAll(refer);
            return new Recommendation(Outcome.REJECT, all);
        }
        if (!refer.isEmpty()) return new Recommendation(Outcome.REFER, refer);
        return new Recommendation(Outcome.APPROVE, List.of("ALL_CHECKS_CLEAR"));
    }

    private static void bureau(BureauReport b, Policy p, List<String> reject, List<String> refer) {
        for (String a : b.alerts()) {
            if (List.of("SUIT_FILED", "WILFUL_DEFAULT", "WRITTEN_OFF", "SETTLED").contains(a)) reject.add("BUREAU_" + a);
        }
        if (b.thinFile() || b.score() == null) refer.add("BUREAU_THIN_FILE");
        else if (b.score() < p.minScore()) refer.add("BUREAU_SCORE_BELOW_" + p.minScore());
        int worst = 0;
        for (BureauReport.Account acc : b.accounts()) {
            List<Integer> dpd = acc.dpd36();
            for (int i = 0; i < Math.min(p.lookbackMonths(), dpd.size()); i++) {
                Integer d = dpd.get(i);
                if (d != null) worst = Math.max(worst, d);
            }
        }
        if (worst >= p.dpdRejectDays()) reject.add("BUREAU_DPD_" + p.dpdRejectDays() + "_PLUS");
        else if (worst >= p.dpdReferDays()) refer.add("BUREAU_DPD_" + p.dpdReferDays() + "_PLUS");
    }
}
