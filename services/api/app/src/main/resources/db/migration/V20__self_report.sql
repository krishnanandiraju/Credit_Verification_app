-- A person downloading their own credit report.
-- RBI (Credit Information Companies) Directions 2025, para 24: whoever holds a report as the individual's
-- representative may not pass it to anyone else and must delete it within six months. So these rows live
-- only in a CONSUMER tenant (our own company), where no bank can reach them.
ALTER TABLE tenant DROP CONSTRAINT tenant_bank_type_check;
ALTER TABLE tenant ADD CONSTRAINT tenant_bank_type_check CHECK (bank_type IN ('UCB', 'STCB', 'DCCB', 'CONSUMER'));

CREATE TABLE self_report (
    id                 uuid PRIMARY KEY,
    tenant_id          uuid NOT NULL REFERENCES tenant(id),
    subject            text NOT NULL,           -- the signed-in person (token sub)
    provider           text NOT NULL,
    status             text NOT NULL CHECK (status IN ('STARTING', 'OTP_SENT', 'FETCHING', 'READY', 'FAILED', 'DELETED')),
    notice_version     text NOT NULL,
    notice_sha256      char(64) NOT NULL,
    consented_at       timestamptz NOT NULL,
    withdrawn_at       timestamptz,
    full_name_enc      bytea,
    dob_enc            bytea,
    pan_enc            bytea,
    pan_bidx           text,
    mobile_enc         bytea,
    challenge_ref      text,
    otp_attempts       int NOT NULL DEFAULT 0,
    otp_expires_at     timestamptz,
    report_enc         bytea,
    raw_enc            bytea,
    raw_sha256         text,
    vendor_ref         text,
    failure_message    text,
    fetched_at         timestamptz,
    expires_at         timestamptz,
    created_at         timestamptz NOT NULL,
    CHECK (status <> 'READY' OR (report_enc IS NOT NULL AND expires_at <= fetched_at + interval '6 months')),
    CHECK (status NOT IN ('FAILED', 'DELETED') OR (report_enc IS NULL AND raw_enc IS NULL AND full_name_enc IS NULL
                                                   AND dob_enc IS NULL AND pan_enc IS NULL AND mobile_enc IS NULL))
);
CREATE INDEX self_report_subject ON self_report (tenant_id, subject, created_at);
CREATE INDEX self_report_pan ON self_report (tenant_id, pan_bidx, created_at);

ALTER TABLE self_report ENABLE ROW LEVEL SECURITY;
ALTER TABLE self_report FORCE ROW LEVEL SECURITY;
CREATE POLICY consumer_tenant_only ON self_report
    USING (tenant_id = cvp_current_tenant())
    WITH CHECK (tenant_id = cvp_current_tenant()
                AND EXISTS (SELECT 1 FROM tenant t WHERE t.id = tenant_id AND t.bank_type = 'CONSUMER'));
GRANT SELECT, INSERT, UPDATE ON self_report TO cvp_app;
