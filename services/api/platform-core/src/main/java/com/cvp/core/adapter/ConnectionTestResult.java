package com.cvp.core.adapter;

public record ConnectionTestResult(boolean ok, String safeMessage) {
    public static ConnectionTestResult ok(String msg) {
        return new ConnectionTestResult(true, msg);
    }

    public static ConnectionTestResult failed(String msg) {
        return new ConnectionTestResult(false, msg);
    }
}
