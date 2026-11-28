package com.cvp.core.port;

import java.time.LocalDate;

public record KycRequest(DocType docType, String docNumber, String nameToMatch, LocalDate dobToMatch) {
    public enum DocType { PAN, DRIVING_LICENCE, VOTER_ID, PASSPORT, GSTIN }
}
