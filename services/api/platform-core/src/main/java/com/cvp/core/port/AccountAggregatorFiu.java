package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

/** Async: execute() normally returns Pending with the consent handle; completion arrives by webhook. */
public interface AccountAggregatorFiu extends ExternalCheckAdapter<AaConsentRequest, AaResult> {
    @Override
    default Class<AaConsentRequest> requestType() {
        return AaConsentRequest.class;
    }
}
