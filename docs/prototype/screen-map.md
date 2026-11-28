# Screen map (from prototype)

Source: [`sahakar-verify.html`](./sahakar-verify.html), "Screens & navigation" page. Open the HTML file in a browser to click through. "Sahakar Verify" is a placeholder product name.

## Navigation

| Module | Screens (indented = drawer / sub-screen) |
| --- | --- |
| Workspace | Dashboard |
| CRM | Leads → New lead, Convert to applicant · Applicants → Applicant detail, Capture consent |
| Verification | Cases → Case detail → KYC check, Bureau pull + report, Field visit, Credit decision |
| Bank admin | Credit bureaus → Credentials form, Test connection · Users & roles · Audit log |
| Phase 2 | Account Aggregator statements · GST / ITR pull · Video KYC · Field agent mobile app · Platform console |

## Key flows

- **Flow A, loan verification (credit officer):** Lead → Convert (PAN, DOB) → Applicant → **Consent (OTP)** → Open case → KYC → **Bureau pull** → Field visit → Decision
- **Flow B, bureau setup (bank admin):** Credit bureaus → Connect → Pick UAT / Production → Enter IDs + secrets → **Save to vault** → Test connection → Enable
- **Flow C, field visit (field agent):** My field visits → Case → Submit report + geo-tag → Back to officer

Bold steps are hard gates: no bureau pull without consent on record, and no pull without an enabled bureau for that bank. In production these gates are enforced server-side (see `docs/architecture/02-architecture.md`).

## Screen list

| ID | Screen | Route | Roles | Key actions |
| --- | --- | --- | --- | --- |
| S01 | Sign in & bank selection | — | All | Log in with bank SSO / OTP; pick bank if user belongs to several |
| S02 | Dashboard | `#dashboard` | Admin, Officer, Auditor | Open cases, pending decisions, visits, bureau health |
| S03 | Leads list | `#leads` | Admin, Officer | Create lead, filter, convert to applicant |
| S04 | New lead / convert (drawer) | — | Admin, Officer | Capture basic details; on convert add PAN, DOB |
| S05 | Applicants list | `#applicants` | Admin, Officer | Search, see consent state |
| S06 | Applicant detail | `#applicant-…` | Admin, Officer | Profile, consent, open case |
| S07 | Consent capture (drawer) | — | Admin, Officer | Show consent text, send OTP, record consent |
| S08 | Cases list | `#cases` | All | Filter by status, owner |
| S09 | Case detail | `#case-…` | All (actions by role) | KYC, bureau pull, report, field visit, decision |
| S10 | Bureau report view | inside S09 | Admin, Officer, Auditor | Score, accounts, DPD grid, enquiries |
| S11 | Field visit report (drawer) | inside S09 | Field agent | Outcome, remarks, geo-tag, photos |
| S12 | Credit bureaus | `#integrations` | Admin | Connect, edit, test, enable/disable per bureau |
| S13 | Bureau credentials (drawer) | — | Admin | Environment, IDs, write-only secrets, certificate |
| S14 | Users & roles | `#users` | Admin | Invite users, role matrix |
| S15 | Audit log | `#audit` | Admin, Auditor | Search and export audit trail |
| P01 | Platform console (not in demo) | — | Platform ops | Onboard banks, adapter health, usage & billing |

## Roles in the prototype

Bank admin, Credit officer, Field agent, Auditor (read-only). Production adds a **Checker / Sanctioning authority** role for maker-checker on decisions and a **Platform operator** role that can never see tenant PII (see architecture doc, section 6).

## What the prototype mocks

All bureau calls, scores, KYC status and the OTP are simulated in the browser; the "vault" keeps only a fingerprint. Nothing in the prototype is a real integration.
