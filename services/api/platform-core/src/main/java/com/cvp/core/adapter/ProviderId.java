package com.cvp.core.adapter;

/** Every external provider the platform can call. Sandbox twins are separate ids on purpose. */
public enum ProviderId {
    BUREAU_CIBIL(Kind.BUREAU, false),
    BUREAU_EXPERIAN(Kind.BUREAU, false),
    BUREAU_EQUIFAX(Kind.BUREAU, false),
    BUREAU_CRIF(Kind.BUREAU, false),
    /** Protean (formerly NSDL e-Gov) Online PAN Verification, on the bank's own registration. */
    KYC_PROTEAN_PAN(Kind.KYC, false),
    /** Setu Account Aggregator gateway (FIU side), on the bank's own FIU registration. */
    AA_SETU(Kind.ACCOUNT_AGGREGATOR, false),
    BUREAU_SANDBOX(Kind.BUREAU, true),
    CONSUMER_BUREAU_SANDBOX(Kind.CONSUMER_BUREAU, true),
    KYC_SANDBOX(Kind.KYC, true),
    AADHAAR_SANDBOX(Kind.AADHAAR, true),
    AA_SANDBOX(Kind.ACCOUNT_AGGREGATOR, true),
    SMS_SANDBOX(Kind.SMS, true);

    public enum Kind {
        BUREAU, KYC, AADHAAR, ACCOUNT_AGGREGATOR, SMS,
        /** A person fetching their own report. Never usable in a bank's loan case. */
        CONSUMER_BUREAU
    }

    private final Kind kind;
    private final boolean synthetic;

    ProviderId(Kind kind, boolean synthetic) {
        this.kind = kind;
        this.synthetic = synthetic;
    }

    public Kind kind() {
        return kind;
    }

    /** Synthetic providers return fixtures and must never be enabled for a production tenant. */
    public boolean synthetic() {
        return synthetic;
    }
}
