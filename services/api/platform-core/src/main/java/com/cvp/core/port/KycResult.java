package com.cvp.core.port;

/**
 * nameMatchScore 0-100 (100 or 0 when the vendor only answers yes/no). status is the vendor's document
 * status, e.g. PAN OPERATIVE / INOPERATIVE. dobMatch and event are null when the vendor does not give
 * them; event is a marker on a valid PAN such as DEATH or MERGER.
 */
public record KycResult(boolean valid, int nameMatchScore, String status, Boolean aadhaarSeeded, Boolean dobMatch, String event) {
    public KycResult(boolean valid, int nameMatchScore, String status, Boolean aadhaarSeeded) {
        this(valid, nameMatchScore, status, aadhaarSeeded, null, null);
    }
}
