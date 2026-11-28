package com.cvp.app.web;

/** Also returned for another tenant's ids: RLS hides the row, so cross-tenant looks like not-found. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String what) {
        super(what + " not found");
    }
}
