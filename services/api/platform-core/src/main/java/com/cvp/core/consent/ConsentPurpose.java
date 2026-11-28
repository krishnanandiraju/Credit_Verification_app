package com.cvp.core.consent;

/** Purposes a borrower can consent to. Bureau pulls must also match a CIC permissible purpose. */
public enum ConsentPurpose {
    CREDIT_APPRAISAL,
    KYC_VERIFICATION,
    INCOME_VERIFICATION,
    FIELD_VERIFICATION
}
