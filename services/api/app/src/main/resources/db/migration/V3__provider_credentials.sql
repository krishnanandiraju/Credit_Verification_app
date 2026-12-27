-- Provider credentials entered by the bank. Encrypted in the app with the tenant's own key before they
-- get here; the database never sees clear text. See docs/adr/0008-encrypted-provider-credentials.md.
CREATE TABLE provider_credential (
    id                 uuid PRIMARY KEY,
    tenant_id          uuid NOT NULL REFERENCES tenant(id),
    provider           text NOT NULL,
    environment        text NOT NULL CHECK (environment IN ('SANDBOX', 'UAT', 'PRODUCTION')),
    values_enc         bytea,                 -- NULL once replaced: old secrets are wiped, the record stays
    fingerprint        char(64) NOT NULL,     -- keyed HMAC, so a secret cannot be guessed from it
    created_by         text NOT NULL,
    created_at         timestamptz NOT NULL,
    last_test_ok       boolean,
    last_test_message  text,
    last_test_at       timestamptz,
    last_test_by       text
);
CREATE INDEX provider_credential_latest ON provider_credential (tenant_id, provider, created_at DESC);

ALTER TABLE provider_credential ENABLE ROW LEVEL SECURITY;
ALTER TABLE provider_credential FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON provider_credential USING (tenant_id = cvp_current_tenant()) WITH CHECK (tenant_id = cvp_current_tenant());
GRANT SELECT, INSERT ON provider_credential TO cvp_app;
GRANT UPDATE (values_enc, last_test_ok, last_test_message, last_test_at, last_test_by) ON provider_credential TO cvp_app;

-- A wiped secret cannot be brought back or swapped for another one.
CREATE OR REPLACE FUNCTION provider_credential_only_wipe() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.values_enc IS DISTINCT FROM OLD.values_enc AND NEW.values_enc IS NOT NULL THEN
        RAISE EXCEPTION 'stored credentials cannot be changed, only wiped';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER provider_credential_guard BEFORE UPDATE ON provider_credential FOR EACH ROW EXECUTE FUNCTION provider_credential_only_wipe();

COMMENT ON COLUMN provider_config.credential_ref IS 'provider_credential.id in use';

-- Async checks (Account Aggregator): the page the applicant approves on, and a short lease so two
-- people pressing refresh cannot start two paid data fetches.
ALTER TABLE verification_check ADD COLUMN action_url text;
ALTER TABLE verification_check ADD COLUMN poll_lease_until timestamptz;
