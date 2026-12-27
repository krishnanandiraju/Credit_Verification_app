package com.cvp.core.port;

/** START fills challengeRef only; VERIFY fills report only. */
public record ConsumerReportResult(String challengeRef, BureauReport report) {
    public static ConsumerReportResult otpSent(String challengeRef) {
        return new ConsumerReportResult(challengeRef, null);
    }

    public static ConsumerReportResult of(BureauReport report) {
        return new ConsumerReportResult(null, report);
    }
}
