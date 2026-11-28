package com.cvp.core.port;

import java.math.BigDecimal;
import java.util.List;

public record AaResult(String consentHandle, String consentStatus, List<Statement> statements) {
    public AaResult {
        statements = statements == null ? List.of() : List.copyOf(statements);
    }

    public record Statement(String fipId, String maskedAccount, String accountType, BigDecimal avgMonthlyCredit,
                            int bounceCount, BigDecimal monthlyEmiOutflow) {}
}
