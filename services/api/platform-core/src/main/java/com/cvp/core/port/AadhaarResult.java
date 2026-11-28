package com.cvp.core.port;

/** maskedNumber is "XXXX-XXXX-1234". authRef is the AUA/KUA response reference. */
public record AadhaarResult(boolean authenticated, String maskedNumber, String authRef, String responseCode,
                            String otpTxnId, String ekycName, String ekycDob, String ekycGender) {}
