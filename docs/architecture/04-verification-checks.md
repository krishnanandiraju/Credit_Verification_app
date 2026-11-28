# 04 · Verification checks framework (field, desk, digital)

Status: **PROPOSED, not built.** Extends `02-architecture.md`. Tags as in `docs/README.md`: [V] checked, [K] background knowledge not re-checked, [A] design assumption, [VENDOR] needs vendor/bank input, [GAP] unconfirmed.

Goal: one framework that runs every check Astute/PAMAC-type vendors do for co-op banks, whether the work is done by an API, a back-office desk, an email to HR, or a field agent, and gives the bank's back office allocation, TAT, QC and MIS. Which checks the client actually buys from those vendors is **[GAP]**; the list below is the usual industry set [K].

## 1. Roles

### 1.1 What exists today (main @ d022ad3)

| Role | Where defined | Enforced in code? |
| --- | --- | --- |
| `credit_officer` (maker) | `services/api/app/src/main/java/com/cvp/app/web/Roles.java:5`, `deploy/local/keycloak/realm-sucb.json:29` | Yes |
| `sanction_authority` (checker on decisions) | `Roles.java:8`, `realm-sucb.json:30`, `DecisionService.java:61` | Yes |
| `bank_admin` (provider config; maker and checker are two admins) | `Roles.java:6`, `realm-sucb.json:31` | Yes |
| `auditor` (read-only, audit export) | `Roles.java:7`, `realm-sucb.json:32` | Yes |
| `branch_manager` (branch-scoped read) | `realm-sucb.json:33` | No ("not enforced yet") |
| `field_agent` | `realm-sucb.json:34` | No ("Phase 2") |
| `platform_ops`, `platform_support` | `docs/architecture/02-architecture.md:119` only | No (doc only, no realm entry) |

Count: **4 enforced, 6 in the Keycloak realm, 8 in the docs.** The prototype (`docs/prototype/screen-map.md:46`) shows 4.

### 1.2 New roles this framework needs [A]

| Role | Who | Does |
| --- | --- | --- |
| `verification_ops` | Bank back office (CPU / hub) | Initiates and allocates checks, does desk checks (tele, email, document), chases TAT. Maker on check reports. |
| `verification_qc` | Bank back office, senior | Checker on check reports (approve / rework / override outcome), QC sampling, fraud flags. Cannot QC own work (same rule as `approval_request.checker <> maker`). |
| `vendor_admin` | Outsourced agency supervisor | Sees only checks allocated to the agency; reallocates among own agents; vendor MIS and invoices. |
| `field_agent` (now real) | Bank staff or vendor agent | Sees only own assigned tasks, masked PII, mobile app only. |

`branch_manager` becomes enforced as branch-scoped read on checks. Total after this: **10 tenant roles + 2 platform roles**. External actors with no login: employer HR verifier and references (one-time signed link only).

Open: does the bank want `verification_ops` and `credit_officer` merged in small UCBs? Make it a tenant setting (role bundle), not a code fork [A].

## 2. Check catalog

Every check is a row in a per-tenant **check catalog** (versioned), not a code branch.

| Check type | Mode | How | Evidence | Typical TAT [K] |
| --- | --- | --- | --- | --- |
| `RESIDENCE_FIELD` (address, field visit) | FIELD | Agent visits, form + geo-tagged photos | Photos (door, nameplate, landmark), GPS + accuracy, neighbour check, agent selfie | 24–72 h |
| `OFFICE_FIELD` (business/office visit) | FIELD | Same, at workplace | Photos (signboard, premises), stock/activity notes | 48–72 h |
| `ADDRESS_DIGITAL` (DAV) | DIGITAL | SMS/WhatsApp link to applicant; applicant captures live photo/video at home in browser; GPS vs geocoded address; DIGIPIN where available [K] | Live capture, GPS, device fingerprint | Same day |
| `EMPLOYMENT_EMAIL` | DESK + EMAIL | Signed form link emailed to employer HR (see §6) | Signed response, mail headers, domain checks | 2–5 days |
| `EMPLOYMENT_TELE` / `REFERENCE_TELE` | DESK | Masked-number call bridge with recording, scripted questionnaire | Recording hash, answers | 1–2 days |
| `ITR` | AUTO | ITR/26AS/AIS via licensed provider or AA where available [VENDOR] | Provider payload hash | Minutes |
| `GST` | AUTO | GSTIN status + returns via GSP/aggregator [VENDOR] | Provider payload | Minutes |
| `BANK_STATEMENT_AA` | AUTO | Existing `ACCOUNT_AGGREGATOR` adapter path (FIU onboarding blocked, see `integrations/adapters.md:51`) | FI data hash, analysis | Minutes–hours |
| `DOCUMENT_VERIFY` (salary slip, property papers) | DESK | Upload + checklist; optional issuer callback | Files + checklist | 1–2 days |

Catalog row fields: `type`, `mode`, `adapter` (AUTO only), `form_schema` (JSON Schema, versioned), `required_evidence[]`, `tat_hours`, `geofence_m`, `outcome_codes[]`, `qc_sample_pct`, `allowed_assignees` (internal / vendor), `consent_purpose`, `retention_days`.

## 3. Data model and lifecycle

Reuse `verification_case` and `verification_check`. AUTO checks keep the current `CheckRunner` path. Human checks add a **task** layer:

- `verification_check.kind` gains the types above (migration V3).
- `check_task`: one human work item per check attempt: `assignee_type` (USER/VENDOR), `assignee_id`, `vendor_id`, `due_at`, `status`, `form_version`, `report_enc`, `outcome`.
- `check_evidence`: `task_id`, object-store key, `sha256`, `captured_at` (device), `received_at` (server), `lat/lng/accuracy`, `device_id`, `exif_stripped`. Hash goes into the audit chain.
- `vendor`, `vendor_agent`, `allocation_rule` (pincode/branch → vendor or agent, weight, capacity), `business_calendar` per tenant.
- All new tables get `tenant_id` + RLS like V1/V2; vendor users additionally filtered by `vendor_id` in the policy [A].

```mermaid
stateDiagram-v2
  [*] --> Requested
  Requested --> Allocated: rule or ops
  Allocated --> Accepted: agent/vendor accepts
  Allocated --> Allocated: reallocate
  Accepted --> InProgress: visit started / email sent / call placed
  InProgress --> Submitted: report + evidence
  Submitted --> QcPending
  QcPending --> Completed: QC approves
  QcPending --> Rework: QC returns
  Rework --> InProgress
  Completed --> [*]
  Requested --> Cancelled
  Allocated --> Cancelled
```

Outcome on `Completed`: `POSITIVE`, `NEGATIVE`, `REFER` (discrepancy), `UNABLE_TO_VERIFY` (address not found, door locked x2, HR no response). Outcome feeds the existing decision recommendation; a `NEGATIVE` mandatory check blocks `READY_FOR_DECISION` unless overridden through maker-checker [A].

## 4. Allocation, TAT, SLA

- Auto-allocation by pincode → vendor/agent rule, then least-loaded agent within capacity; manual override by `verification_ops` is audited.
- TAT clock runs on the tenant business calendar; pauses on `ON_HOLD_APPLICANT` (applicant not reachable) with reason code.
- Timers: accept-by, visit-by, submit-by, QC-by. Breach → escalation to `verification_ops` then branch manager; breach reason mandatory.
- Vendor scorecard: TAT %, QC rejection %, fraud flags, cost per check. Billing export reconciles vendor invoices per completed check (a real back-office pain [A]).

## 5. Field agent app

Recommendation: **native Android first** (Kotlin, or Flutter), PWA only as a fallback [A]. Reason: a PWA cannot reliably detect mock GPS, rooted devices or camera-roll injection; Android can use Play Integrity, `isFromMockProvider`/`isMock`, and CameraX-only capture.

- Login: Keycloak OIDC + device binding + app PIN; TOTP not practical in the field, so bound device is the second factor [A].
- Offline-first: pull assigned tasks, encrypted local store, auto-purge after submit or after N days unsynced.
- Masked PII: name, address, phone via call bridge only; no full Aadhaar/PAN on device.
- Capture: in-app camera only, server-side watermark (task id, time, lat/lng), hash on device and re-verified on upload.
- Geo checks: distance from geocoded address vs `geofence_m`; visit timestamp vs route plausibility.
- Fraud signals for QC: same photo hash across cases, same GPS for different addresses, many visits in implausible time, selfie mismatch against agent profile.

## 6. Employment verification by email: spoofing controls

Risk: the applicant supplies the HR email, so they can supply their own or a friend's address, a look-alike domain (`infosys-hr.co`), or a free webmail box. A reply email itself is forgeable.

Controls [A unless tagged]:
1. **Never trust applicant-supplied domain alone.** Resolve the employer to a known domain from the bank's employer master (seeded from MCA company data / prior verified cases [VENDOR]). Mismatch → route to tele or field check.
2. Reject free webmail (`gmail.com`, `yahoo.*`, `outlook.com`, `rediffmail.com` ...) except for a flagged small-employer path that forces tele + field.
3. Domain checks before sending: MX exists, domain age via RDAP (new < 180 days → flag), look-alike distance to known employer domain.
4. **No free-text reply.** Email carries a one-time signed link (short expiry, single use) to a form; HR answers structured questions (employed? since? designation? salary band?). Optional second step: HR verifies via OTP to the same mailbox.
5. Send from the platform's own domain with SPF, DKIM, DMARC `p=reject`; per-tenant sender name. If replies are accepted at all, require DKIM pass aligned to the employer domain and DMARC pass.
6. Record IP, user agent and time of the form response; flag if it matches the applicant's own session device/IP.
7. Prefer stronger sources where available: EPFO/UAN employment history via licensed provider, 26AS/AIS TDS by employer TAN [VENDOR, K].

## 7. DPDP and RBI concerns

- **Consent notice must itemise these checks** (field visit, contacting employer, references, photos of premises). Current `consent.purposes` / `data_sources` arrays cover this if the catalog adds purpose codes [A]. DPDP Act 2023 + DPDP Rules 2025 apply [K; verify against `compliance/regulatory-control-matrix.md`].
- **Third parties are data principals too**: HR staff, references, neighbours, family in photos. Collect minimum (name, designation, answer), no photos of people unless required, blur option, short retention.
- **Vendors are data processors** under a DPA with the bank: purpose-bound, no reuse, deletion on completion, breach notice timelines. Vendor agents see masked data only.
- **RBI outsourcing**: field verification can be outsourced, but the bank keeps the decision and must do vendor due diligence, audit rights and a board-approved outsourcing policy [K; map to RBI RCB outsourcing directions Nov 2025 in the matrix].
- Retention per check type in the catalog; evidence purged on schedule with a tombstone in the audit chain.
- Call recordings: announce recording; DPDP consent for the call recipient [A].

## 8. Reporting

- Per-check report (PDF, signed hash) and a consolidated case verification report for the sanction file.
- MIS: pending by stage/age, TAT compliance, outcome mix by branch/vendor/agent, QC rework rate, fraud flags, vendor billing.
- Auditor sees all of it read-only; exports go through existing maker-checker on data export.

## 9. Phasing [A]

1. **P1 (backend, no app):** catalog, task layer, allocation, TAT, QC maker-checker, `EMPLOYMENT_EMAIL`, `REFERENCE_TELE` (manual call logging first), `ADDRESS_DIGITAL` link flow, roles in §1.2.
2. **P2:** Android field app, vendor portal, evidence fraud signals, billing export.
3. **P3:** `ITR`, `GST`, `BANK_STATEMENT_AA` adapters (blocked on vendor/FIU onboarding).

## 10. Questions for the client

1. Which checks do they buy from Astute/PAMAC today, at what TAT and price? (rate card)
2. Field visits by own staff, vendors, or both?
3. Is native Android acceptable for field agents (company or personal devices)?
4. Sender domain for verification email: platform domain or the bank's?
5. Do they hold an employer master list, or start empty?
