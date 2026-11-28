package com.cvp.core.port;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Normalised bureau enquiry. Each adapter maps this to its vendor's wire format. */
public record BureauRequest(
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String pan,
        String mobile,
        List<Address> addresses,
        String purposeCode,
        String loanType,
        BigDecimal loanAmount,
        EnquiryType enquiryType) {

    public enum EnquiryType { HARD, SOFT }

    public BureauRequest {
        addresses = addresses == null ? List.of() : List.copyOf(addresses);
    }
}
