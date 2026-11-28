package com.cvp.core.port;

/**
 * v1 (ADR-0005): the platform does not store full Aadhaar numbers. The number is passed through
 * once to the bank's AUA/KUA and dropped; only the reference and the last 4 digits are kept.
 */
public record AadhaarRequest(char[] aadhaarNumber, AuthType authType, String otpTxnId, char[] otp, String consentRef) {
    public enum AuthType { OTP_REQUEST, OTP_VERIFY, OFFLINE_XML, FACE }

    @Override
    public String toString() {
        return "AadhaarRequest[authType=" + authType + ", redacted]";
    }
}
