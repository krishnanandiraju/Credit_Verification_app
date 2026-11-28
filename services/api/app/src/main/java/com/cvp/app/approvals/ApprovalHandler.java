package com.cvp.app.approvals;

import java.util.Map;
import java.util.UUID;

/** Applies an approved maker-checker request. Runs in the approver's transaction. */
public interface ApprovalHandler {
    String type();

    /** Role the checker must hold (without ROLE_ prefix). */
    String checkerRole();

    void apply(UUID approvalId, String maker, Map<String, Object> payload);

    default void onReject(UUID approvalId, Map<String, Object> payload) {}
}
