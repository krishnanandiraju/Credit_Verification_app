# Bank staff screens: endpoints and gaps

Checked against `main` at d022ad3 on 30 Dec 2026. Code: [`apps/web`](../../apps/web).

## 1. Screen to endpoint

| Screen | Works today with | Missing |
| --- | --- | --- |
| Application queue | Nothing. Falls back to "Open a case by its ID" | G1 list, G2 assign |
| Queue batch approve/reject | `GET /approvals`, `POST /approvals/{id}/approve` and `/reject`, one call each | G1 to select from |
| Applicant: Profile | `GET /cases/{id}`, `GET /applicants/{id}` | G3 case fields, G4 server masking |
| Applicant: Documents | Nothing | G5 |
| Applicant: Credit checks | `GET /cases/{id}`, `POST /cases/{id}/checks/{id}/run`, `GET .../result` | Aadhaar OTP endpoints exist, but no screen yet |
| Applicant: Audit trail, and bank-wide Audit trail | `GET /audit/verify` (auditor) | G6 |
| Officer decision | `GET /cases/{id}/recommendation`, `POST /cases/{id}/decision` | |
| Approvals | `GET /approvals`, `POST /approvals/{id}/approve` and `/reject` | G7 readable reasons, G8 names |

All paths start with `/api/v1`.

## 2. Endpoints and fields to add

| # | Needed | Why |
| --- | --- | --- |
| G1 | `GET /cases` with search, status, product, branch, sort and page | The queue. It should page on the server; the screen now expects the whole list |
| G2 | `POST /cases/{id}/assignee`, and an assignee column | "Assign to me" |
| G3 | On a case: reference number, loan amount, branch. On an applicant: account number | None of these is stored. The profile says so instead of showing a blank |
| G4 | Masked applicant by default, and `POST /applicants/{id}/reveal` with field and reason, limited by role | Today `GET /applicants/{id}` sends full PAN and mobile to every permitted role, including auditors. The screen masks them on arrival, but **a person using browser tools can still see them** |
| G5 | Documents: list, upload, download, review with reason; virus scan; object storage; a rule that blocks unmasked Aadhaar | Nothing exists. Storage waits for the cloud decision (ADR-0002) |
| G6 | `GET /audit/events` by case, user, action and date, with before/after and reason | Events are stored but cannot be read. Only status changes record from/to |
| G7 | Decrypted officer notes on `GET /approvals`, and the reason linked from the audit event | The API stores both reasons encrypted, but no endpoint returns them. **The sanction authority cannot read why the officer decided** |
| G8 | User ID to name | Approvals show "User dbbbac06" |
| G9 | Require a reason on the server | `note` on approve/reject and `notes` on a decision are optional in the API. Only the screen enforces them |
| G10 | `verification_ops` role in Keycloak and the API | Verifier role, proposed in PR #3. Until then loan officers verify documents |

## 3. Rules built into the screens

- Every approve, reject, refer, override and document review opens one dialog that needs a reason. Going against the recommendation also needs a reason code.
- Reasons that contain a PAN, or 9 or more digits in a row, are refused.
- PAN, mobile and account numbers show the last 4 characters. Loan officers, verifiers and sanction authorities can reveal one value at a time; it hides after 30 seconds. In live mode a reveal is a separate audited read (`reason=REVEAL_PAN`).
- Aadhaar shows only the last 4 digits. The full number is never stored (ADR-0005), so no role can reveal it.
- Rejecting an approval request returns the case to the officer. It does not reject the loan. A loan is rejected when the officer proposes "Reject" and the sanction authority approves that.
- A bureau pull asks for confirmation first, because it is a hard enquiry.

## Field and desk checks (sample data only)
Screens for the third-party checks in section 3 of the loan lifecycle PDF, following the design in docs PR #3. Not built in the API:

| Screen action | Endpoint needed |
| --- | --- |
| List checks for the bank or one case | `GET /api/v1/verifications?caseId=` |
| Record a result with a reason | `POST /api/v1/verifications/{id}/complete` |

Also missing: allocating checks to agencies, visit photos and location, the field agent's own app, and feeding results into the recommendation. "Record signed consent" is a sample-data action too; the API has a consent endpoint, but this screen does not call it yet.
