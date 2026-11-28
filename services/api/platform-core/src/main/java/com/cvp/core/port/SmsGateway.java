package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

public interface SmsGateway extends ExternalCheckAdapter<SmsRequest, SmsResult> {
    @Override
    default Class<SmsRequest> requestType() {
        return SmsRequest.class;
    }
}
