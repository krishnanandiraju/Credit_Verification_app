package com.cvp.app.web;

/** A hard gate refused the action. code is stable and machine-readable; message has no PII. */
public class BusinessRuleException extends RuntimeException {
    private final String code;

    public BusinessRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
