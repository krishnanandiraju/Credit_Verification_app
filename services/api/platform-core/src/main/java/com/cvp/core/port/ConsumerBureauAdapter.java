package com.cvp.core.port;

import com.cvp.core.adapter.ExternalCheckAdapter;

/**
 * A person fetching their own report through us as their authorised representative. Separate from
 * {@link BureauAdapter}, which is a bank's enquiry under its bureau membership.
 *
 * <p>Two steps: START makes the bureau send an OTP to the mobile number on its own file, VERIFY
 * returns the report. On VERIFY, {@code INVALID_INPUT} means only "wrong OTP". [ASSUMPTION] No bureau's
 * consumer API spec is in hand; the first real adapter may change this shape.
 */
public interface ConsumerBureauAdapter extends ExternalCheckAdapter<ConsumerReportRequest, ConsumerReportResult> {
    @Override
    default Class<ConsumerReportRequest> requestType() {
        return ConsumerReportRequest.class;
    }
}
