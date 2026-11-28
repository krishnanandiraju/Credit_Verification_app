package com.cvp.core.decision;

import static org.assertj.core.api.Assertions.assertThat;

import com.cvp.core.adapter.ProviderId.Kind;
import com.cvp.core.decision.RecommendationEngine.CheckInput;
import com.cvp.core.decision.RecommendationEngine.Outcome;
import com.cvp.core.port.BureauReport;
import com.cvp.core.port.KycResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecommendationEngineTest {
    static BureauReport report(Integer score, int recentDpd, List<String> alerts) {
        List<Integer> dpd = new ArrayList<>(Collections.nCopies(36, 0));
        dpd.set(2, recentDpd);
        var acc = new BureauReport.Account("PSU_BANK", "HOME_LOAN", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO, LocalDate.of(2020, 1, 1), true, dpd);
        return new BureauReport(score, "v", score == null, List.of(acc), List.of(), alerts);
    }

    static RecommendationEngine.Recommendation rec(CheckInput... in) {
        return RecommendationEngine.recommend(List.of(in), RecommendationEngine.Policy.defaults());
    }

    static CheckInput bureau(BureauReport r) {
        return new CheckInput(Kind.BUREAU, true, "SUCCEEDED", null, r);
    }

    static final CheckInput KYC_OK = new CheckInput(Kind.KYC, true, "SUCCEEDED", null, new KycResult(true, 100, "OPERATIVE", true));

    @Test
    void cleanApplicantApproved() {
        assertThat(rec(bureau(report(780, 0, List.of())), KYC_OK).outcome()).isEqualTo(Outcome.APPROVE);
    }

    @Test
    void lowScoreOrDpd30Referred() {
        assertThat(rec(bureau(report(600, 0, List.of())), KYC_OK).reasons()).containsExactly("BUREAU_SCORE_BELOW_650");
        assertThat(rec(bureau(report(780, 30, List.of())), KYC_OK).outcome()).isEqualTo(Outcome.REFER);
        assertThat(rec(bureau(report(null, 0, List.of())), KYC_OK).reasons()).containsExactly("BUREAU_THIN_FILE");
    }

    @Test
    void seriousDelinquencyRejected() {
        assertThat(rec(bureau(report(780, 90, List.of())), KYC_OK).outcome()).isEqualTo(Outcome.REJECT);
        assertThat(rec(bureau(report(780, 0, List.of("SUIT_FILED"))), KYC_OK).reasons()).contains("BUREAU_SUIT_FILED");
        assertThat(rec(bureau(report(780, 0, List.of())), new CheckInput(Kind.KYC, true, "SUCCEEDED", null,
                new KycResult(false, 0, "INVALID", null))).outcome()).isEqualTo(Outcome.REJECT);
    }

    @Test
    void incompleteMandatoryCheckReferred() {
        assertThat(rec(new CheckInput(Kind.BUREAU, true, "FAILED_FINAL", "NO_RECORD", null), KYC_OK).reasons()).containsExactly("BUREAU_NO_HIT");
        assertThat(rec(bureau(report(780, 0, List.of())), new CheckInput(Kind.KYC, true, "CANCELLED", "CONSENT", null)).reasons())
                .containsExactly("KYC_NOT_COMPLETED");
        assertThat(rec(bureau(report(780, 0, List.of())), new CheckInput(Kind.KYC, false, "CANCELLED", null, null)).outcome())
                .isEqualTo(Outcome.APPROVE);
    }
}
