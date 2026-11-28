package com.cvp.core.consent;

import com.cvp.core.adapter.ProviderId;
import com.cvp.core.tenancy.TenantId;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * A borrower consent captured by the bank (Data Fiduciary). We are its Data Processor.
 * dataSources are provider kinds (BUREAU, KYC, ...); notice is versioned per bank and language.
 */
public record ConsentRecord(
        UUID id,
        TenantId tenantId,
        UUID applicantId,
        Set<ConsentPurpose> purposes,
        Set<ProviderId.Kind> dataSources,
        String noticeVersion,
        String language,
        Channel channel,
        String capturedBy,
        Instant capturedAt,
        Instant validUntil,
        String artefactHash,
        Instant withdrawnAt) {

    public enum Channel { OTP, ESIGN, AA_ARTEFACT, WET_SIGNATURE_SCAN }

    public ConsentRecord {
        purposes = Set.copyOf(purposes);
        dataSources = Set.copyOf(dataSources);
        if (!validUntil.isAfter(capturedAt)) throw new IllegalArgumentException("validUntil must be after capturedAt");
    }
}
