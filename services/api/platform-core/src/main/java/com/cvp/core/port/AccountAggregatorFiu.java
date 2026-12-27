package com.cvp.core.port;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ExternalCheckAdapter;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.tenancy.TenantContext;

/**
 * Async. {@code execute} creates the consent request and returns Pending with the page the applicant
 * approves on. {@code poll} then moves it forward: consent approved, data session created, data fetched.
 */
public interface AccountAggregatorFiu extends ExternalCheckAdapter<AaConsentRequest, AaResult> {
    @Override
    default Class<AaConsentRequest> requestType() {
        return AaConsentRequest.class;
    }

    /**
     * Continues from {@code ref}, the last reference this adapter returned. Failure classes mean:
     * VENDOR_DOWN and AUTH = transient, poll again with the same ref; RETRYABLE = this request is spent,
     * start again with a new consent; CONSENT = the applicant refused, revoked or let it lapse.
     */
    AdapterResult<AaResult> poll(TenantContext tenant, ResolvedCredentials credentials, VendorRef ref, AaConsentRequest request);
}
