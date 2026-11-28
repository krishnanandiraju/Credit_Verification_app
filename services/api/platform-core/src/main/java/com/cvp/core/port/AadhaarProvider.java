package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

public interface AadhaarProvider extends ExternalCheckAdapter<AadhaarRequest, AadhaarResult> {
    @Override
    default Class<AadhaarRequest> requestType() {
        return AadhaarRequest.class;
    }
}
