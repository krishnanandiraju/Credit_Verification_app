-- Each bank's Keycloak realm is pinned to its tenant: a token's iss must match, so a realm admin
-- cannot mint tokens for another bank by adding a tenant_id mapper.
ALTER TABLE tenant ADD COLUMN oidc_issuer text UNIQUE;

-- Maker-checker: a change is proposed by one user and applied only after a different user approves.
CREATE TABLE approval_request (
    id                uuid PRIMARY KEY,
    tenant_id         uuid NOT NULL REFERENCES tenant(id),
    type              text NOT NULL CHECK (type IN ('PROVIDER_CONFIG_CHANGE', 'CASE_DECISION')),
    target_id         text NOT NULL,
    payload_canonical text NOT NULL,
    payload_sha256    char(64) NOT NULL,
    status            text NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXPIRED')),
    maker             text NOT NULL,
    made_at           timestamptz NOT NULL,
    expires_at        timestamptz NOT NULL,
    checker           text,
    checked_at        timestamptz,
    checker_note_enc  bytea,
    CHECK (checker IS NULL OR checker <> maker)
);
-- At most one open request per target, so two makers cannot race.
CREATE UNIQUE INDEX approval_one_pending ON approval_request (tenant_id, type, target_id) WHERE status = 'PENDING';

CREATE TABLE case_decision (
    id               uuid PRIMARY KEY,
    tenant_id        uuid NOT NULL REFERENCES tenant(id),
    case_id          uuid NOT NULL REFERENCES verification_case(id),
    approval_id      uuid NOT NULL REFERENCES approval_request(id),
    outcome          text NOT NULL CHECK (outcome IN ('APPROVE', 'REJECT', 'REFER')),
    recommendation   text NOT NULL,
    reason_codes     text[] NOT NULL,
    notes_enc        bytea,
    decided_by       text NOT NULL,
    approved_by      text NOT NULL,
    decided_at       timestamptz NOT NULL,
    UNIQUE (case_id)
);

ALTER TABLE approval_request ENABLE ROW LEVEL SECURITY;
ALTER TABLE approval_request FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON approval_request USING (tenant_id = cvp_current_tenant()) WITH CHECK (tenant_id = cvp_current_tenant());
ALTER TABLE case_decision ENABLE ROW LEVEL SECURITY;
ALTER TABLE case_decision FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON case_decision USING (tenant_id = cvp_current_tenant()) WITH CHECK (tenant_id = cvp_current_tenant());

GRANT SELECT, INSERT ON approval_request TO cvp_app;
GRANT UPDATE (status, checker, checked_at, checker_note_enc) ON approval_request TO cvp_app;
GRANT SELECT, INSERT ON case_decision TO cvp_app;
