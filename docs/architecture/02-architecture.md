# 02 · Architecture

Status: **PROPOSED.** Assumes the stack in `01-tech-stack.md` (Java/Spring modular monolith, PostgreSQL, Kubernetes on an Indian cloud region). Tags: [V] checked this session, [K] background knowledge, [A] my design choice, [VENDOR] needs vendor access.

## 1. System context

```mermaid
flowchart LR
  subgraph Bank["Co-op bank (tenant)"]
    staff[Bank staff<br/>admin · officer · checker · auditor]
    los[Bank LOS / CBS<br/>or Sahakar DigiLoan]
    soc[Bank SOC / SIEM]
  end
  agent[Field agent<br/>Android app, phase 2]
  borrower[Applicant<br/>OTP consent, AA consent]
  subgraph Platform["Verification platform (India region)"]
    app[(Web app + API)]
  end
  subgraph Ext["Licensed providers"]
    cic[Credit bureaus<br/>CIBIL · Experian · Equifax · CRIF]
    kyc[KYC provider<br/>PAN · DL · Voter ID · Passport]
    aua[Aadhaar via AUA/KUA<br/>StCB or ASA]
    aa[Account Aggregator<br/>via FIU TSP]
    sms[SMS / email gateway<br/>DLT-registered]
  end
  staff --> app
  los <-->|REST + signed webhooks| app
  agent --> app
  borrower --> app
  app -->|bank's own membership creds| cic
  app --> kyc
  app --> aua
  app --> aa
  app --> sms
  app -->|security events| soc
```

Key point: every bureau, AUA/KUA and AA call is made **on behalf of a specific bank, using that bank's own membership/credentials/keys**. The platform is never itself a bureau member or FIU. [A; bureau acceptance of this model is the #1 open risk, see `docs/open-questions.md`]

## 2. Containers

| Container | Tech | Notes |
| --- | --- | --- |
| `web` | React SPA served from CDN-less in-region ingress (no global CDN) | CSP headers, SRI, no third-party scripts. [A] |
| `api` | Spring Boot modular monolith, stateless pods (3+ replicas across AZs) | All business logic and adapters. |
| `worker` | Same image as `api`, `role=worker` profile | Runs outbox dispatch, adapter calls, retries, scheduled jobs (retention, key rotation reminders). |
| `keycloak` | Keycloak, HA (2+ pods), own Postgres DB | Realm per bank. |
| `postgres` | Managed Postgres (Multi-AZ), cross-region read replica in DR | One cluster for pooled tenants; dedicated clusters for silo tenants. |
| `redis` | Managed Redis, TLS + AUTH | No PII. |
| `object store` | S3 + Object Lock | Buckets: `reports-raw`, `documents`, `field-photos`, `audit-anchors`, `exports`. |
| `kms / hsm` | Cloud KMS + CloudHSM cluster | Per-tenant CMK; HSM for Aadhaar vault + signing. |
| `egress proxy` | Squid/Envoy with allow-list | The only path out; vendor IPs fixed so bureaus can IP-whitelist us. [K: bureaus commonly whitelist IPs] |
| `observability` | OTel collector, Prometheus, Loki, Tempo, Grafana | In-region, 180-day log retention minimum [V: CERT-In]. |

## 3. Backend modules

```
api/
  platform-core      tenancy context, error model, idempotency, outbox, clock (NTP-synced)
  identity           Keycloak integration, RBAC/ABAC, maker-checker
  tenancy            bank onboarding, branches, settings, feature flags, silo/pooled routing
  crm                leads, applicants (co-applicants, guarantors)
  consent            consent ledger, notices, OTP, artefacts (bureau, AA, Aadhaar), withdrawal
  cases              case aggregate, check plan, state machine, SLA/TAT timers
  checks-kyc         PAN/DL/Voter/Passport via KycProvider port
  checks-aadhaar     Aadhaar auth/eKYC via AadhaarProvider port + Aadhaar Data Vault
  checks-bureau      BureauAdapter port, normalised report, raw store
  checks-aa          AccountAggregatorFiu port, FI data decrypt, statement analysis
  checks-field       field visit tasks, agent assignment, geo evidence (phase 2)
  decision           rules → recommendation; human decision with maker-checker
  vault              per-tenant credential storage (write-only), certificate expiry
  audit              hash-chained event log, export, anchoring
  documents          uploads, AV scan, PDF report generation (signed)
  notifications      SMS/email/in-app via DLT-registered templates
  integration-api    public REST for LOS/CBS, webhooks, API keys + mTLS
  reporting          MIS, TAT, usage/billing metering (no PII in aggregates)
adapters/
  bureau-cibil  bureau-experian  bureau-equifax  bureau-crif
  kyc-<provider>  aadhaar-<asa-or-stcb>  aa-<fiu-tsp>  sms-<provider>
  bureau-sandbox  kyc-sandbox  aa-sandbox   ← deterministic fakes for dev/test
```

Module rules (enforced with Spring Modulith/ArchUnit tests): modules talk through published interfaces and domain events only; only `vault` can decrypt credentials; only `checks-aadhaar` can touch the Aadhaar vault; adapters depend on `platform-core` ports and nothing else. [A]

## 4. Case lifecycle

```mermaid
stateDiagram-v2
  [*] --> Draft
  Draft --> AwaitingConsent: open case
  AwaitingConsent --> InProgress: consent recorded (covers all planned checks)
  InProgress --> InProgress: check completes / fails / retried
  InProgress --> ReadyForDecision: all mandatory checks terminal
  ReadyForDecision --> PendingApproval: maker records decision
  PendingApproval --> Decided: checker approves
  PendingApproval --> ReadyForDecision: checker returns
  Decided --> Closed
  AwaitingConsent --> Withdrawn: consent refused / withdrawn
  InProgress --> Withdrawn: consent withdrawn
  Closed --> [*]
  Withdrawn --> [*]
```

- A case holds a **check plan** (per bank product policy, e.g. "Home loan > ₹25L: PAN, Aadhaar, 2 bureaus, AA 12 months, residence + office visit").
- Each check is its own state machine: `Pending → Requested → Succeeded | Failed(retryable) | Failed(final) | Expired`.
- Hard gates (server-side, not just UI): no check without a matching, unexpired consent; no bureau call without an enabled bureau config for that tenant; no decision without all mandatory checks terminal. [A, mirrors prototype]
- TAT timers start at consent and pause on states the bank configures as "with applicant". [A]

## 5. Multi-tenancy and isolation

- **Pooled (default, Tier 1–2 UCBs, DCCBs):** shared schema, every table has `tenant_id`, Postgres RLS policies `USING (tenant_id = current_setting('app.tenant_id')::uuid)`. The app sets `app.tenant_id` per transaction from the verified token; the DB role used by the app has `NOBYPASSRLS`. [A]
- **Silo (Tier 3–4 UCBs, StCBs that ask):** dedicated Postgres cluster and buckets, same code; routing by tenant registry. [A]
- **Crypto isolation in both modes:** per-tenant KMS key wraps per-tenant data keys. One tenant's key cannot decrypt another's data even if RLS fails. [A]
- **Tests:** every release runs a cross-tenant suite: tokens for tenant A against every endpoint with tenant B ids must return 404/403, and DB-level tests run raw SQL as the app role with the wrong `app.tenant_id`. [A]

## 6. Identity and access

- Login: Keycloak realm per bank, MFA mandatory (TOTP or WebAuthn), session idle timeout 15 min, absolute 8 h, concurrent-session limit. [A]
- Roles: `bank_admin`, `credit_officer` (maker), `sanction_authority` (checker), `field_agent`, `auditor` (read-only, can export audit), `branch_manager` (branch-scoped read), plus platform roles `platform_ops` and `platform_support`.
- Scope: role × branch (ABAC). An officer sees cases for their branches only. [A]
- **Platform staff cannot see tenant PII.** `platform_support` gets case metadata only; access to PII requires a bank-approved, time-boxed "break-glass" grant that is audited and visible to the bank. [A]
- Maker-checker: bureau config changes, user role elevation, decision approval, data export. [A]
- Service accounts for LOS integration: API key + mTLS client cert per tenant, IP allow-list. [A]

## 7. Data protection

**Classification** [A]

| Class | Examples | Storage rule |
| --- | --- | --- |
| C4 Restricted | Aadhaar number, biometrics, bureau credentials, private keys | Aadhaar only in Aadhaar Data Vault (HSM-backed) [V]; biometrics never stored; creds only in `vault` |
| C3 Confidential PII | PAN, name, DOB, mobile, address, bank statements, bureau reports, photos | Field-level encryption (AES-256-GCM, per-tenant DEK) + blind index (HMAC-SHA256) for exact search |
| C2 Internal | Case status, check metadata, user ids | Encrypted at rest (storage level) |
| C1 Public | Product docs | — |

**Encryption**
- In transit: TLS 1.2+ (1.3 preferred) everywhere, internal too; mTLS between ingress and pods via cert-manager. [A]
- At rest: storage-level (KMS) for all volumes, DB, buckets, backups; plus app-level field encryption for C3/C4. [A]
- Envelope scheme: tenant CMK (KMS) → wraps tenant DEK (rotated yearly, re-wrap on CMK rotation) → encrypts fields. DEK cached in memory ≤ 5 min. [A]
- Aadhaar: reference key = random UUID (not a hash) mapped to the encrypted Aadhaar number inside the ADV; keys in HSM; business tables hold only reference key + last 4 digits. [V: UIDAI ADV FAQs/Circular 14 of 2025]
- **v1 recommendation: do not store full Aadhaar numbers at all.** Use the bank's AUA/KUA (or StCB's) for auth/eKYC and keep only the response reference, masked number and eKYC XML signature verification result. That keeps us out of ADV scope until we have to be in it. [A ❓]

**Logging hygiene:** a log-masking filter drops/masks PAN, Aadhaar, mobile, account numbers; CI test greps logs from the integration suite for PII patterns and fails the build. [A]

## 8. Consent ledger

- Every external check needs a consent record: `{tenant, applicant, purposes[], data_sources[], notice_version, language, channel (OTP/eSign/AA), captured_by, captured_at, valid_until, artefact_hash, withdrawn_at}`. [A]
- Bureau pulls: bank's CIC "permissible purpose" + borrower consent; notice text per bank, versioned. [K: CICRA s.19/20 and CIC Rules restrict use to specified purposes]
- AA: the AA consent artefact (signed JWS) is stored as-is and is the source of truth for FI fetch scope and expiry. [K: ReBIT spec]
- DPDP: notice in English + one of the Eighth Schedule languages on request; withdrawal as easy as giving; the bank is the Data Fiduciary and we are its Data Processor. [V: DPDP Rules notified Nov 2025, main duties from ~May 2027]
- Withdrawal stops pending checks and triggers retention review, but does not delete data the bank must keep under RBI/PMLA rules. [K]

## 9. Adapter framework

All external integrations implement a port in `platform-core`; the case engine never calls a vendor SDK directly. Full contracts are in `docs/integrations/adapters.md`. Common behaviour enforced by a shared `AdapterExecutor`: [A]

- Credentials resolved at call time from `vault` for `(tenant, provider, environment)`; plaintext never leaves the call stack.
- Idempotency key per check attempt; vendor-side duplicate enquiry protection (a duplicate bureau enquiry hurts the borrower's score). [K]
- Timeouts, circuit breaker and bulkhead per `(tenant, provider)` (Resilience4j); retry only on classified-retryable errors.
- Raw request/response (redacted request, full response) stored encrypted in `reports-raw` with SHA-256 hash recorded in the audit log; normalised result stored in Postgres.
- Every adapter ships with a **sandbox twin** that returns deterministic fixtures so the full flow works without vendor access.
- Health: synthetic "test connection" per tenant config, surfaced on S12.

## 10. Audit log

- Append-only table `audit_event(id, tenant_id, seq, at, actor, actor_type, action, target, before_hash, after_hash, ip, ua, reason, prev_hash, hash)`; `hash = SHA-256(prev_hash || canonical_json(event))`, chain per tenant. [A]
- DB role for the app has `INSERT` only on this table (no UPDATE/DELETE); a trigger rejects modifications. [A]
- Every hour, the latest hash per tenant is written to an Object-Lock (compliance mode) bucket and signed with an HSM key, so tampering with the DB is detectable even by a DBA. [A]
- Covered events: logins, MFA, role changes, every PII read (who viewed which applicant), every check, every config/secret change (fingerprint only), exports, break-glass, decisions. [A]
- Auditor role can verify the chain and export by date range (CSV + signed PDF). [A]

## 11. Retention and erasure

Defaults below are placeholders; each bank sets its policy and we enforce it. [A]

| Data | Default retention | Basis |
| --- | --- | --- |
| KYC records of customers | 5 years after relationship ends / case closure | [K: PMLA Rules / RBI KYC MD] |
| Bureau reports | Per bank policy (often loan tenure + years) | [K] bank policy; CIC terms may restrict |
| Leads/applicants never converted to loan | 180 days after case closure, then delete | [A] DPDP purpose limitation |
| Audit log | 10 years | [A] conservative; confirm with banks |
| Security/system logs | ≥ 180 days hot in India, 1 year archive | [V: CERT-In 180 days] |

Erasure = crypto-shredding where possible (destroy the per-applicant data key) plus row deletion; audit log keeps the event but not the PII. [A]

## 12. Integration with bank systems

- REST API (OpenAPI) for LOS/CBS: create applicant, open case with check plan, get status, get report PDF/JSON.
- Webhooks: `case.status_changed`, `check.completed`, `decision.recorded`; HMAC-SHA256 signature + timestamp, retries with backoff, replay protection.
- Batch SFTP fallback for banks without APIs (CSV in, PDF/CSV out). [A]
- Sahakar DigiLoan (NUCFDC) integration: unknown partner model [V: research doc gap]. Treat as a later adapter.

## 13. Non-functional targets [A]

| Item | Target |
| --- | --- |
| Availability (business hours 08:00–22:00 IST) | 99.9% monthly |
| API p95 latency (excluding vendor time) | < 300 ms |
| RPO / RTO | 15 min / 4 h (cross-region DR) |
| Scale v1 | 50 banks, 2,000 users, 100k cases/month |
| Vendor call timeout | bureau 30 s, KYC 10 s, AA async (webhook) |
