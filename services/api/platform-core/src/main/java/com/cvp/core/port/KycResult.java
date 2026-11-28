package com.cvp.core.port;

/** nameMatchScore 0-100. status is the vendor's document status, e.g. PAN OPERATIVE / INOPERATIVE. */
public record KycResult(boolean valid, int nameMatchScore, String status, Boolean aadhaarSeeded) {}
