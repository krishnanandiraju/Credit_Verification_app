package com.cvp.core.port;

import java.time.LocalDate;

/** challengeRef and otp are set only for VERIFY. */
public record ConsumerReportRequest(Step step, String fullName, LocalDate dateOfBirth, String pan, String mobile,
                                    String challengeRef, char[] otp) {
    public enum Step { START, VERIFY }

    @Override
    public String toString() {
        return "ConsumerReportRequest[step=" + step + ", redacted]";
    }
}
