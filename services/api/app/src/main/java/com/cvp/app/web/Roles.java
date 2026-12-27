package com.cvp.app.web;

/** Role names as they appear in the token's roles claim (Keycloak realm roles). */
public final class Roles {
    public static final String OFFICER = "hasRole('credit_officer')";
    public static final String ADMIN = "hasRole('bank_admin')";
    public static final String AUDITOR = "hasRole('auditor')";
    /** A member of the public, only in a CONSUMER tenant's realm. */
    public static final String BORROWER = "hasRole('borrower')";
    public static final String OFFICER_OR_AUDITOR = "hasAnyRole('credit_officer','auditor','sanction_authority')";

    private Roles() {}
}
