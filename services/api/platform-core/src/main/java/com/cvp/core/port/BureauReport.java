package com.cvp.core.port;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Normalised bureau report. Raw vendor report is stored separately (encrypted). */
public record BureauReport(
        Integer score,
        String scoreVersion,
        boolean thinFile,
        List<Account> accounts,
        List<Enquiry> enquiries,
        List<String> alerts) {

    public BureauReport {
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
        enquiries = enquiries == null ? List.of() : List.copyOf(enquiries);
        alerts = alerts == null ? List.of() : List.copyOf(alerts);
    }

    /** dpd36: days-past-due per month, most recent first, up to 36 entries. */
    public record Account(
            String lenderType,
            String productType,
            BigDecimal sanctioned,
            BigDecimal currentBalance,
            BigDecimal overdue,
            LocalDate opened,
            boolean open,
            List<Integer> dpd36) {
        public Account {
            dpd36 = dpd36 == null ? List.of() : List.copyOf(dpd36);
        }
    }

    public record Enquiry(LocalDate date, String lenderType, String purpose, BigDecimal amount) {}
}
