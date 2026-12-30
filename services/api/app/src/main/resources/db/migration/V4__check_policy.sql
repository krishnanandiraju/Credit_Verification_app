-- Which checks a bank requires for each loan type. Set by a bank_admin, approved by a second one.
-- V3 belongs to the provider credentials change, V20 to the borrower's own report.
CREATE TABLE check_policy (
    id               uuid PRIMARY KEY,
    tenant_id        uuid NOT NULL REFERENCES tenant(id),
    product          text NOT NULL CHECK (product ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    version          int NOT NULL,
    required_checks  text[] NOT NULL CHECK (cardinality(required_checks) > 0
                         AND required_checks <@ ARRAY['BUREAU', 'KYC', 'AADHAAR', 'ACCOUNT_AGGREGATOR']),
    approval_id      uuid NOT NULL REFERENCES approval_request(id),
    proposed_by      text NOT NULL,
    approved_by      text NOT NULL CHECK (approved_by <> proposed_by),
    approved_at      timestamptz NOT NULL,
    UNIQUE (tenant_id, product, version)
);

-- The policy version a case was opened under. NULL: the bank had set none.
ALTER TABLE verification_case ADD COLUMN check_policy_id uuid REFERENCES check_policy(id);

ALTER TABLE approval_request DROP CONSTRAINT approval_request_type_check;
ALTER TABLE approval_request ADD CONSTRAINT approval_request_type_check
    CHECK (type IN ('PROVIDER_CONFIG_CHANGE', 'CASE_DECISION', 'CHECK_POLICY_CHANGE'));

ALTER TABLE check_policy ENABLE ROW LEVEL SECURITY;
ALTER TABLE check_policy FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON check_policy USING (tenant_id = cvp_current_tenant()) WITH CHECK (tenant_id = cvp_current_tenant());
-- Versions are added, never changed, so an auditor can see what applied to an old case.
GRANT SELECT, INSERT ON check_policy TO cvp_app;
