# cvp-api

Spring Boot 3.5 / Java 21 modular monolith. Gradle multi-project.

| Module | What it holds |
| --- | --- |
| `platform-core` | Pure Java, no Spring. Adapter contract and ports (bureau, KYC, Aadhaar, AA, SMS), tenancy types, `FieldCipher` (AES-256-GCM, per-tenant DEK, AAD = tenant+field), `BlindIndex`, `ConsentGate`, `AuditChain` + `CanonicalJson`, `PiiMasker`, `Verhoeff`. |
| `app` | Spring Boot app: Flyway schema with RLS, tenant binding, audit service, applicants, consent, cases, `CheckRunner`, REST API, OIDC resource server. |
| `adapters/*-sandbox` | Deterministic synthetic providers. Refused for production tenants. |
| `adapters/kyc-protean` | PAN verification on the bank's Protean registration. Built from Protean's public document; not yet run against Protean. |
| `adapters/aa-setu` | Bank statements through Setu's Account Aggregator gateway. Built from Setu's public docs; not yet run against Setu. |
| `tools/provider-simulator` | Synthetic Protean and Setu servers for tests and demos. Not a dependency of the app. |
| `adapters/bureau-cibil` | **[VENDOR] stub.** No wire format invented; every call fails `NOT_CONFIGURED` until the onboarding kit arrives. |

## Run tests

```bash
./gradlew test                 # unit tests
./gradlew test -Pintegration   # + Testcontainers Postgres (needs Docker)
```

## Run locally

```bash
docker compose -f ../../deploy/local/docker-compose.yml up --build
curl localhost:8080/actuator/health
```

Keycloak runs at `localhost:8081` with realm `sucb` (synthetic bank). After the API starts once, register the bank:
`docker compose -f ../../deploy/local/docker-compose.yml exec -T postgres psql -U cvp_owner -d cvp < ../../deploy/local/seed-dev-tenant.sql`.
Seeded users (`officer1`, `sanction1`, `admin1`, `admin2`, `auditor1`, temp password `Local-Dev-Only-1!`) must change password and enrol TOTP at first login; password grant is disabled. Tokens carry `tenant_id`, flat `roles` and audience `cvp-api`.

Borrower page: `http://localhost:8080/my-report/`, user `borrower1`, same temp password (sample data only).

Kubernetes: `deploy/helm/cvp-api` (pre-upgrade migration Job runs Flyway as owner via `CVP_MIGRATEONLY=true`; app pods have Flyway off and never see owner credentials; non-root, read-only root FS, NetworkPolicy, PDB, HPA, zone spread). Secrets are referenced, never created.

## Hard gates enforced server-side

1. **Tenant** comes only from the verified token; unknown or suspended tenant = 403. Another tenant's ids return 404 (RLS hides them).
2. **Consent**: a check runs only with a matching, unexpired, non-withdrawn consent covering its data source and purpose. Withdrawal cancels pending checks; a case that loses a mandatory check ends as `WITHDRAWN`.
3. **Provider**: must be enabled for the tenant; synthetic providers cannot be enabled or run for a `PRODUCTION` tenant.
4. **Bureau at-most-once**: one idempotency key per attempt (unique in DB); a timeout after send sets `OUTCOME_UNKNOWN` and blocks re-pull until reconciled.
5. **Audit**: every write and every PII read appends to a per-tenant SHA-256 chain in the same transaction. App role has INSERT/SELECT only; a trigger blocks UPDATE/DELETE/TRUNCATE even for the owner; `GET /api/v1/audit/verify` recomputes the chain. Audit details reject PII.
6. **Keys**: `prod` profile refuses to start with the dev key provider.
7. **Maker-checker**: provider config changes, required checks and case decisions apply only after a *different* user with the checker role approves (service rule + DB CHECK). One pending request per item; 72 h expiry; payload hash re-checked on approval. Acting on an expired request returns 409 `APPROVAL_EXPIRED`.
   A real provider can go live only with credentials that passed a connection test, and the approval covers that exact version.
   Live banks can use only live provider environments, and test banks can never use them.
8. **Decisions**: the engine only recommends (placeholder thresholds, `RecommendationEngine.Policy`). Overriding it requires reason codes. It never recommends `APPROVE` for a case opened before the bank set its required checks (`NO_CHECK_POLICY`). A sanction authority approves; rejection returns the case to the officer.
9. **Aadhaar (ADR-0005)**: number used for the AUA call only, wiped after, never stored or audited; raw response not stored; applicant keeps last 4 + AUA reference.
10. **Identity**: tokens must come from a configured realm (`cvp.security.realms[n].issuer/jwk-set-uri`), carry audience `cvp-api`, and match the tenant's pinned `oidc_issuer`. Production tenants must have an issuer pinned.

**Required checks**: a bank_admin sets the checks for each loan type (`HOME_LOAN`, ...) and a second one approves. A case cannot be opened without them, the officer cannot make them optional, and once any policy exists a loan type without one is refused. Changes apply to new cases; old versions are kept.

11. **Own report (ADR-0008)**: only in a `CONSUMER` tenant (service rule + RLS policy), only for the signed-in person, never readable by staff roles. Deleted after six months or on request; three requests a day per person and per PAN.

## API (v1)

| Method | Path | Role |
| --- | --- | --- |
| POST | `/api/v1/applicants` | credit_officer |
| GET | `/api/v1/applicants/{id}` (audited PII read) | officer / auditor / sanction_authority |
| POST | `/api/v1/applicants/{id}/consents` | credit_officer |
| POST | `/api/v1/consents/{id}/withdraw` | credit_officer |
| POST | `/api/v1/cases` | credit_officer |
| GET | `/api/v1/cases/{id}` | officer / auditor / sanction_authority |
| POST | `/api/v1/cases/{caseId}/checks/{checkId}/run` | credit_officer |
| GET | `/api/v1/cases/{caseId}/checks/{checkId}/result` | officer / auditor / sanction_authority |
| POST | `/api/v1/cases/{caseId}/checks/{checkId}/aadhaar/otp` · `/aadhaar/verify` | credit_officer |
| GET | `/api/v1/cases/{id}/recommendation` | officer / auditor / sanction_authority |
| POST | `/api/v1/cases/{id}/decision` (maker; 202 + approvalId) | credit_officer |
| PUT | `/api/v1/admin/providers/{provider}` (maker; 202 + approvalId) | bank_admin |
| GET | `/api/v1/admin/providers` (status and form fields, never secrets) | bank_admin |
| PUT | `/api/v1/admin/providers/{provider}/credentials` (write-only) | bank_admin |
| POST | `/api/v1/admin/providers/{provider}/test` | bank_admin |
| POST | `/api/v1/cases/{caseId}/checks/{checkId}/refresh` (Account Aggregator) | credit_officer |
| GET | `/api/v1/check-policies` | bank_admin / credit_officer / sanction_authority / auditor |
| PUT | `/api/v1/admin/check-policies/{product}` `{"requiredChecks":["BUREAU","KYC"]}` (maker; 202 + approvalId) | bank_admin |
| GET | `/api/v1/approvals?status=PENDING` | bank_admin / sanction_authority / auditor |
| POST | `/api/v1/approvals/{id}/approve` · `/reject` (checker ≠ maker) | bank_admin for provider config and required checks, sanction_authority for decisions |
| GET | `/api/v1/audit/verify` | auditor |
| GET | `/api/v1/me/credit-report-notice` | borrower |
| POST / GET | `/api/v1/me/credit-reports` (request with consent / list own) | borrower |
| POST | `/api/v1/me/credit-reports/{id}/verify` (OTP) | borrower |
| GET | `/api/v1/me/credit-reports/{id}` · `/{id}/pdf` | borrower |
| DELETE | `/api/v1/me/credit-reports/{id}` (withdraws consent, wipes data) | borrower |

## Sandbox fixtures (bureau, by PAN suffix)

`0000F` no record · `1111F` thin file · `2222F` suit filed + written off · `8888F` auth failure · `9999F` timeout (outcome unknown) · anything else: deterministic score 300-900.
Own report: same suffixes, but the fourth letter must be P (e.g. `ABCPE1234F`); OTP `123456`.
KYC: `0000F` invalid, `5555F` inoperative. Aadhaar: OTP `123456`. AA: VUA starting `pending` returns async.
Real adapters against the simulator: fixtures are listed in `ProviderSimulator`.

## Not built yet (next)

- KMS/HSM key provider and secret-store vault (blocked on cloud choice, ADR-0002)
- Keycloak production setup (HA, own DB, realm-per-bank provisioning, WebAuthn), branch-scoped ABAC
- PDF reports, bank-configurable decision policy
- Hourly audit anchoring to WORM storage; retention/erasure jobs
- ArchUnit module-boundary tests; PII-in-logs CI check; ingress/TLS in the chart
- Bureau, Aadhaar and SMS adapters (need onboarding kits)
- Screens for officers: today only provider setup has a screen, everything else is API only
