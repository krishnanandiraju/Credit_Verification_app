-- Core schema. Runs as the schema owner (migration role), never as the application role.
-- Tenant isolation: every tenant table has tenant_id + FORCE ROW LEVEL SECURITY. The app sets
-- app.tenant_id per connection checkout; with no tenant bound, policies match nothing.

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cvp_app') THEN
        CREATE ROLE cvp_app NOLOGIN NOBYPASSRLS;
    END IF;
END $$;

CREATE OR REPLACE FUNCTION cvp_current_tenant() RETURNS uuid
    LANGUAGE sql STABLE AS $$ SELECT nullif(current_setting('app.tenant_id', true), '')::uuid $$;

-- Tenant registry (not RLS-scoped: read to resolve the token's tenant). App can only read it.
CREATE TABLE tenant (
    id           uuid PRIMARY KEY,
    code         text NOT NULL UNIQUE,
    name         text NOT NULL,
    bank_type    text NOT NULL CHECK (bank_type IN ('UCB', 'STCB', 'DCCB')),
    environment  text NOT NULL CHECK (environment IN ('SANDBOX', 'UAT', 'PRODUCTION')),
    status       text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE applicant (
    id             uuid PRIMARY KEY,
    tenant_id      uuid NOT NULL REFERENCES tenant(id),
    full_name_enc  bytea NOT NULL,
    dob_enc        bytea,
    gender         text,
    pan_enc        bytea,
    pan_bidx       text,
    mobile_enc     bytea,
    mobile_bidx    text,
    address_enc    bytea,
    -- ADR-0005: never the full Aadhaar number. Last 4 + AUA/KUA reference only.
    aadhaar_last4  char(4) CHECK (aadhaar_last4 ~ '^[0-9]{4}$'),
    aadhaar_ref    text,
    created_by     text NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX applicant_pan_bidx ON applicant (tenant_id, pan_bidx);
CREATE INDEX applicant_mobile_bidx ON applicant (tenant_id, mobile_bidx);

CREATE TABLE consent (
    id              uuid PRIMARY KEY,
    tenant_id       uuid NOT NULL REFERENCES tenant(id),
    applicant_id    uuid NOT NULL REFERENCES applicant(id),
    purposes        text[] NOT NULL CHECK (cardinality(purposes) > 0),
    data_sources    text[] NOT NULL CHECK (cardinality(data_sources) > 0),
    notice_version  text NOT NULL,
    language        text NOT NULL,
    channel         text NOT NULL CHECK (channel IN ('OTP', 'ESIGN', 'AA_ARTEFACT', 'WET_SIGNATURE_SCAN')),
    captured_by     text NOT NULL,
    captured_at     timestamptz NOT NULL,
    valid_until     timestamptz NOT NULL CHECK (valid_until > captured_at),
    artefact_hash   text NOT NULL CHECK (artefact_hash ~ '^[0-9a-f]{64}$'),
    withdrawn_at    timestamptz,
    withdrawn_by    text,
    withdrawal_reason text
);
CREATE INDEX consent_applicant ON consent (tenant_id, applicant_id);

-- A consent is immutable except for a one-time withdrawal.
CREATE OR REPLACE FUNCTION consent_only_withdraw() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'consent records cannot be deleted';
    END IF;
    IF OLD.withdrawn_at IS NOT NULL THEN
        RAISE EXCEPTION 'consent already withdrawn';
    END IF;
    IF (NEW.id, NEW.tenant_id, NEW.applicant_id, NEW.purposes, NEW.data_sources, NEW.notice_version, NEW.language,
        NEW.channel, NEW.captured_by, NEW.captured_at, NEW.valid_until, NEW.artefact_hash)
       IS DISTINCT FROM
       (OLD.id, OLD.tenant_id, OLD.applicant_id, OLD.purposes, OLD.data_sources, OLD.notice_version, OLD.language,
        OLD.channel, OLD.captured_by, OLD.captured_at, OLD.valid_until, OLD.artefact_hash) THEN
        RAISE EXCEPTION 'consent fields are immutable; only withdrawal is allowed';
    END IF;
    IF NEW.withdrawn_at IS NULL OR NEW.withdrawn_by IS NULL THEN
        RAISE EXCEPTION 'withdrawal requires withdrawn_at and withdrawn_by';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER consent_guard BEFORE UPDATE OR DELETE ON consent FOR EACH ROW EXECUTE FUNCTION consent_only_withdraw();

CREATE TABLE provider_config (
    tenant_id               uuid NOT NULL REFERENCES tenant(id),
    provider                text NOT NULL,
    environment             text NOT NULL CHECK (environment IN ('SANDBOX', 'UAT', 'PRODUCTION')),
    enabled                 boolean NOT NULL DEFAULT false,
    -- Pointer into the secret store; the secret itself never lives in this database.
    credential_ref          text,
    credential_fingerprint  text,
    updated_by              text NOT NULL,
    updated_at              timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, provider)
);

CREATE TABLE verification_case (
    id            uuid PRIMARY KEY,
    tenant_id     uuid NOT NULL REFERENCES tenant(id),
    applicant_id  uuid NOT NULL REFERENCES applicant(id),
    product       text NOT NULL,
    status        text NOT NULL CHECK (status IN ('AWAITING_CONSENT', 'IN_PROGRESS', 'READY_FOR_DECISION',
                                                  'PENDING_APPROVAL', 'DECIDED', 'CLOSED', 'WITHDRAWN')),
    created_by    text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX case_applicant ON verification_case (tenant_id, applicant_id);

CREATE TABLE verification_check (
    id               uuid PRIMARY KEY,
    tenant_id        uuid NOT NULL REFERENCES tenant(id),
    case_id          uuid NOT NULL REFERENCES verification_case(id),
    kind             text NOT NULL CHECK (kind IN ('BUREAU', 'KYC', 'AADHAAR', 'ACCOUNT_AGGREGATOR')),
    provider         text NOT NULL,
    purpose          text NOT NULL,
    mandatory        boolean NOT NULL DEFAULT true,
    status           text NOT NULL CHECK (status IN ('PENDING', 'REQUESTED', 'SUCCEEDED', 'FAILED_RETRYABLE',
                                                     'FAILED_FINAL', 'OUTCOME_UNKNOWN', 'CANCELLED')),
    attempts         int NOT NULL DEFAULT 0,
    consent_id       uuid REFERENCES consent(id),
    last_error_class text,
    last_error_msg   text,
    vendor_ref       text,
    result_enc       bytea,
    raw_enc          bytea,
    raw_sha256       text,
    completed_at     timestamptz,
    updated_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX check_case ON verification_check (tenant_id, case_id);

-- One row per attempt; the unique key is what makes a bureau enquiry at-most-once.
CREATE TABLE check_attempt (
    id               uuid PRIMARY KEY,
    tenant_id        uuid NOT NULL REFERENCES tenant(id),
    check_id         uuid NOT NULL REFERENCES verification_check(id),
    idempotency_key  text NOT NULL,
    started_at       timestamptz NOT NULL,
    finished_at      timestamptz,
    outcome          text,
    latency_ms       int,
    UNIQUE (tenant_id, idempotency_key)
);

-- Append-only, hash-chained audit log (chain per tenant).
CREATE TABLE audit_event (
    id                bigserial PRIMARY KEY,
    tenant_id         uuid NOT NULL REFERENCES tenant(id),
    seq               bigint NOT NULL,
    at                timestamptz NOT NULL,
    actor             text NOT NULL,
    actor_type        text NOT NULL CHECK (actor_type IN ('USER', 'SERVICE', 'SYSTEM')),
    action            text NOT NULL,
    target_type       text,
    target_id         text,
    details_canonical text NOT NULL,
    details           jsonb GENERATED ALWAYS AS (details_canonical::jsonb) STORED,
    client_ip         text,
    prev_hash         char(64) NOT NULL,
    hash              char(64) NOT NULL,
    UNIQUE (tenant_id, seq)
);
CREATE INDEX audit_target ON audit_event (tenant_id, target_type, target_id);

CREATE OR REPLACE FUNCTION audit_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_event is append-only';
END $$;
CREATE TRIGGER audit_no_update BEFORE UPDATE OR DELETE ON audit_event FOR EACH ROW EXECUTE FUNCTION audit_immutable();
CREATE TRIGGER audit_no_truncate BEFORE TRUNCATE ON audit_event FOR EACH STATEMENT EXECUTE FUNCTION audit_immutable();

-- Latest link per tenant; row-locked while appending so seq/prev_hash are serialised.
CREATE TABLE audit_chain_head (
    tenant_id  uuid PRIMARY KEY REFERENCES tenant(id),
    seq        bigint NOT NULL,
    hash       char(64) NOT NULL
);

-- Row-level security
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['applicant', 'consent', 'provider_config', 'verification_case', 'verification_check',
                             'check_attempt', 'audit_event', 'audit_chain_head']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (tenant_id = cvp_current_tenant()) '
                       'WITH CHECK (tenant_id = cvp_current_tenant())', t);
    END LOOP;
END $$;

-- Least privilege for the application role
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO cvp_app;
GRANT SELECT ON tenant TO cvp_app;
GRANT SELECT, INSERT ON applicant TO cvp_app;
GRANT UPDATE (aadhaar_last4, aadhaar_ref) ON applicant TO cvp_app;
GRANT SELECT, INSERT ON consent TO cvp_app;
GRANT UPDATE (withdrawn_at, withdrawn_by, withdrawal_reason) ON consent TO cvp_app;
GRANT SELECT, INSERT, UPDATE ON provider_config TO cvp_app;
GRANT SELECT, INSERT, UPDATE ON verification_case TO cvp_app;
GRANT SELECT, INSERT, UPDATE ON verification_check TO cvp_app;
GRANT SELECT, INSERT, UPDATE ON check_attempt TO cvp_app;
GRANT SELECT, INSERT ON audit_event TO cvp_app;
GRANT USAGE ON SEQUENCE audit_event_id_seq TO cvp_app;
GRANT SELECT, INSERT, UPDATE ON audit_chain_head TO cvp_app;
GRANT EXECUTE ON FUNCTION cvp_current_tenant() TO cvp_app;
