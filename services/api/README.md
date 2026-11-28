# cvp-api

Spring Boot 3.5 / Java 21 modular monolith. Gradle multi-project.

| Module | What it holds |
| --- | --- |
| `platform-core` | Pure Java, no Spring. Adapter contract and ports (bureau, KYC, Aadhaar, AA, SMS), tenancy types, `FieldCipher` (AES-256-GCM, per-tenant DEK, AAD = tenant+field), `BlindIndex`, `ConsentGate`, `AuditChain` + `CanonicalJson`, `PiiMasker`, `Verhoeff`. |
| `app` | Spring Boot app: Flyway schema with RLS, tenant binding, audit service, applicants, consent, cases, `CheckRunner`, REST API, OIDC resource server. |
| `adapters/*-sandbox` | Deterministic synthetic providers. Refused for production tenants. |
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

API calls need a JWT with `sub`, `tenant_id` and `roles` (`credit_officer`, `bank_admin`, `auditor`, `sanction_authority`). Keycloak is not in the compose stack yet.

## Hard gates enforced server-side

1. **Tenant** comes only from the verified token; unknown or suspended tenant = 403. Another tenant's ids return 404 (RLS hides them).
2. **Consent**: a check runs only with a matching, unexpired, non-withdrawn consent covering its data source and purpose. Withdrawal cancels pending checks.
3. **Provider**: must be enabled for the tenant; synthetic providers cannot be enabled or run for a `PRODUCTION` tenant.
4. **Bureau at-most-once**: one idempotency key per attempt (unique in DB); a timeout after send sets `OUTCOME_UNKNOWN` and blocks re-pull until reconciled.
5. **Audit**: every write and every PII read appends to a per-tenant SHA-256 chain in the same transaction. App role has INSERT/SELECT only; a trigger blocks UPDATE/DELETE/TRUNCATE even for the owner; `GET /api/v1/audit/verify` recomputes the chain. Audit details reject PII.
6. **Keys**: `prod` profile refuses to start with the dev key provider.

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
| PUT | `/api/v1/admin/providers/{provider}` | bank_admin |
| GET | `/api/v1/audit/verify` | auditor |

## Sandbox fixtures (bureau, by PAN suffix)

`0000F` no record · `1111F` thin file · `2222F` suit filed + written off · `8888F` auth failure · `9999F` timeout (outcome unknown) · anything else: deterministic score 300-900.
KYC: `0000F` invalid, `5555F` inoperative. Aadhaar: OTP `123456`. AA: VUA starting `pending` returns async.

## Not built yet (next)

- KMS/HSM key provider and secret-store vault (blocked on cloud choice, ADR-0002)
- Keycloak realm setup, MFA, maker-checker on provider config and decisions
- Aadhaar OTP flow endpoint, AA consent webhook, decision module, PDF reports
- Hourly audit anchoring to WORM storage; retention/erasure jobs
- Helm chart; ArchUnit module-boundary tests; PII-in-logs CI check
- Every real vendor adapter (needs onboarding kits)
