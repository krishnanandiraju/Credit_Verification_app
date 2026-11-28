package com.cvp.core.port;

import java.time.LocalDate;
import java.util.List;

/** Account Aggregator consent + FI fetch request (FIU side, ReBIT model). */
public record AaConsentRequest(String customerVua, List<String> fiTypes, LocalDate from, LocalDate to,
                               String purposeCode, String fetchType) {
    public AaConsentRequest {
        fiTypes = List.copyOf(fiTypes);
    }
}
