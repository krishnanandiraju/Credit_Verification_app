package com.cvp.adapters.aa.setu;

import com.cvp.core.port.AaResult;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns decrypted deposit accounts into simple indicators. The bounce and EMI rules read the narration,
 * which every bank writes differently, so they are pointers for the officer and never decide a case.
 * Average credits include transfers between the applicant's own accounts.
 */
final class StatementReader {
    private static final Pattern BOUNCE = Pattern.compile("(?i)\\b(bounce[ds]?|rtn|returned?|insufficient|dishonou?r(ed)?)\\b");
    private static final Pattern EMI = Pattern.compile("(?i)\\b(emi|nach|ecs|loan)\\b");

    private StatementReader() {}

    static List<AaResult.Statement> read(JsonNode fips, LocalDate from, LocalDate to) {
        BigDecimal months = BigDecimal.valueOf(Math.max(1, ChronoUnit.MONTHS.between(from, to)));
        List<AaResult.Statement> out = new ArrayList<>();
        for (JsonNode fip : fips) {
            for (JsonNode acc : fip.path("accounts")) {
                JsonNode data = acc.path("data").path("account");
                if (data.isMissingNode()) continue;
                JsonNode txns = data.path("transactions").path("transaction");
                BigDecimal credit = null;
                BigDecimal emi = null;
                int bounces = 0;
                if (txns.isArray()) { // no transaction list = unknown, not zero
                    credit = BigDecimal.ZERO;
                    emi = BigDecimal.ZERO;
                    for (JsonNode t : txns) {
                        BigDecimal amount = amount(t.path("amount").asText());
                        String narration = t.path("narration").asText().replaceAll("[^A-Za-z0-9]+", " ");
                        boolean bounced = BOUNCE.matcher(narration).find();
                        if (bounced) bounces++;
                        if ("CREDIT".equalsIgnoreCase(t.path("type").asText())) {
                            if (!bounced) credit = credit.add(amount);
                        } else if (!bounced && EMI.matcher(narration).find()) {
                            emi = emi.add(amount);
                        }
                    }
                    credit = credit.divide(months, 2, RoundingMode.HALF_UP);
                    emi = emi.divide(months, 2, RoundingMode.HALF_UP);
                }
                out.add(new AaResult.Statement(fip.path("fipID").asText(), last4(acc.path("maskedAccNumber").asText()),
                        data.path("type").asText().toUpperCase(), credit, bounces, emi));
            }
        }
        return out;
    }

    private static String last4(String masked) {
        String s = masked.replaceAll("[^0-9A-Za-z]", "");
        return "XXXX" + s.substring(Math.max(0, s.length() - 4));
    }

    private static BigDecimal amount(String s) {
        try {
            return new BigDecimal(s.replace(",", "")).abs();
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
