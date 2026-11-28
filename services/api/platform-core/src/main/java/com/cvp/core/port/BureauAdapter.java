package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

public interface BureauAdapter extends ExternalCheckAdapter<BureauRequest, BureauReport> {
    @Override
    default Class<BureauRequest> requestType() {
        return BureauRequest.class;
    }
}
