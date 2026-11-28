package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

public interface KycProvider extends ExternalCheckAdapter<KycRequest, KycResult> {
    @Override
    default Class<KycRequest> requestType() {
        return KycRequest.class;
    }
}
