# Loan lifecycle feature verification

Status: **DRAFT, not legal advice.** Checked 27 Dec 2026 against code at `main` d022ad3, then updated the same day for the fixes in this pull request: both bugs in section 4 and gap 1 in section 6. PR #6 and PR #7 are not reflected here.

Compares the app with `docs/Loan_Lifecycle_Audit_and_Verification.pdf` (PR #4): controls C1-C12 (sections 2C, 2E) and the third-party use cases in section 3. The PDF is a reference, not proof of regulation; section 5 checks its regulatory claims.

## 1. Result

| Status | Rows |
| --- | --- |
| Built+tested (of which 7 sandbox) | 16 |
| Built, untested | 0 |
| Designed only | 23 |
| Missing | 16 |
| Out of scope (bank's job) | 13 |
| **Total** | **68** |

- **No control from C1 to C12 is fully covered.** The app is a pre-sanction bureau, KYC and decision workflow. C1, C3, C4 and C12 are partly built; C2 is mostly designed only.
- **Every working check uses a sandbox adapter**, so nothing here verifies a real borrower yet. The only vendor adapter, CIBIL, is a stub that refuses every call.
- **"Built, untested" is zero because this change added the missing tests.** Section 3 lists them. Two of them exposed bugs, now fixed (section 4).

### How rows are marked

- Each control is split into the separate things the PDF asks for, because one status would hide the gaps.
- **Built+tested**: code exists and a named test exercises it. "(sandbox)" means the provider is synthetic.
- **Built, untested**: code exists, no test.
- **Designed only**: described in a repo document or port, with no working flow. Many of these cite `04-verification-checks.md`, which is a proposal in unmerged PR #3 (92005b0).
- **Missing**: no evidence found in code or design.
- **Out of scope (bank's job)**: happens after sanction or belongs to the bank's own systems and audit. This is my reading of the scope: the bank's LOS/CBS is a separate system (`02-architecture.md:11,27`) and the module list has no disbursement, monitoring or recovery module (`02-architecture.md:57-76`). Confirm with the client.

Short names: `CheckRunner`, `CaseService`, `DecisionService`, `ApprovalService`, `ApplicantService`, `AuditService` are under `services/api/app/src/main/java/com/cvp/app/`; `RecommendationEngine` is under `services/api/platform-core/`. `02-arch` is `docs/architecture/02-architecture.md`; `04-checks` is `docs/architecture/04-verification-checks.md`. Test classes: `Flow` = `PlatformFlowIT`, `DbSec` = `DatabaseSecurityIT`, `Loan` = `LoanLifecycleControlsIT` (new).

## 2. Matrix

### 2.1 Controls C1-C12

| Ref | What the PDF asks for | Status | Evidence and limits |
| --- | --- | --- | --- |
| C1.1 | PAN valid, active and matches the name | Built+tested (sandbox) | `RecommendationEngine:48-53`; `Loan.kycDiscrepancyIsFlaggedInRecommendation`, `SandboxKycProviderTest` |
| C1.2 | Aadhaar identity check | Built+tested (sandbox) | `CheckRunner:205-214`; `Flow.aadhaarOtpFlowStoresOnlyLast4` |
| C1.3 | Consent before any check | Built+tested | `CheckRunner:169-172`; `Flow.endToEndConsentGatedBureauAndKyc`, `Loan.consentMustBeUnexpiredAndCoverThePurpose`, `ConsentGateTest` |
| C1.4 | Other ID proofs (driving licence, voter ID, passport) | Designed only | Listed in `KycRequest:6` and `adapters.md:33`; `CheckRunner:221-224` sends PAN only |
| C1.5 | Address validated | Designed only | `04-checks:42,44`. The address is stored and sent to the bureau, never compared |
| C1.6 | Phone validated | Designed only | Consent OTP in `02-arch:63`. The API accepts `channel: OTP` without sending an OTP; the SMS sandbox adapter is not called |
| C1.7 | Sanctions, watch-list and AML name screening | Missing | No port, adapter, table or design text |
| C1.8 | Re-KYC dates and periodic update | Out of scope (bank's job) | Ongoing duty on the bank's customer master |
| C2.1 | Residence and office visit (CPV) | Designed only | `04-checks:42-43`. No endpoint accepts the `field_agent` role |
| C2.2 | Visit evidence: date, geo-tag, photo, signatory | Designed only | `04-checks:60,98` |
| C2.3 | Quality review, sample re-visits, identical-report detection | Designed only | `04-checks:73-74,99` |
| C2.4 | Agency allocation, turnaround and scorecard | Designed only | `04-checks:61,87-88` |
| C2.5 | Agency empanelment and staff police-verification records | Missing | `04-checks:119` says the bank must vet vendors; no field or document records that it did |
| C2.6 | Only approved check providers can run | Built+tested | `CheckRunner:175-183`; `Flow.makerCheckerRules`, `Loan.checkBlockedAndAuditedWhenProviderNotEnabled`. Covers API providers, not field agencies |
| C3.1 | Bureau score, overdue history, suit filed, wilful default | Built+tested (sandbox) | `RecommendationEngine:67-83`; `RecommendationEngineTest`, `Flow.decisionNeedsSanctionAuthorityApproval`. Thresholds are placeholders |
| C3.2 | Real bureau connection | Designed only | `CibilBureauAdapter:58-61` refuses every call (`CibilBureauAdapterTest`); vendors blocked, `adapters.md:44-47` |
| C3.3 | Declaration of other loans, matched to the bureau report | Missing | No field on applicant or case (`V1__core_schema.sql:26-42,101-111`) |
| C3.4 | Bank statement income check | Designed only | `04-checks:49`. The AA sandbox adapter exists but `CheckRunner:226` refuses it. PR #7 builds this flow |
| C3.5 | Tax return and GST check | Designed only | `04-checks:47-48` |
| C3.6 | Repayment capacity recalculated | Designed only | `StatementAnalyser` in `adapters.md:36`; no code |
| C3.7 | Mandatory checks set by the bank for each product | Built+tested | This PR: `CheckPolicyService`, `CaseService.open`, `V4__check_policy.sql`; `Loan.officerCannotSkipOrDowngradeARequiredCheck`, `Loan.policyChangeNeedsASecondAdminAndKeepsItsHistory`. One list per loan type; no rule by loan amount, and no screen yet |
| C3.8 | Multiple simultaneous loans or applications flagged | Missing | Bureau enquiries are returned but not used by `RecommendationEngine`; `ApplicantService.findByPan` (line 80) has no caller |
| C3.9 | No duplicate bureau pulls | Built+tested (sandbox) | `CheckRunner:153-167,267`; `Flow.bureauTimeoutIsNotAutoRetried`, `Loan.repeatedBureauFailureStopsAtFiveAttempts` |
| C4.1 | Second person sanctions | Built+tested | `ApprovalService:105-106`, `V2__maker_checker_decisions.sql:20`; `Flow.decisionNeedsSanctionAuthorityApproval`, `Loan.onlyAnOfficerCanProposeADecision` |
| C4.2 | Sanction limit by amount and loan type | Missing | One `sanction_authority` role for every case (`DecisionService:62`); a case has no amount |
| C4.3 | No decision until mandatory checks finish | Built+tested | `DecisionService:85-87`; `Flow.decisionNeedsSanctionAuthorityApproval`. The checks come from C3.7 |
| C4.4 | Recommendation, override reason, maker and checker kept | Built+tested | `DecisionService:108-117`; `Loan.overrideReasonAndRecommendationAreKeptWithTheDecision` |
| C4.5 | Late or altered approvals not applied | Built+tested | `ApprovalService:98-110`; `Loan.expiredApprovalIsNotApplied`, `Loan.alteredApprovalPayloadIsNotApplied`, `Loan.approvingAnExpiredRequestIsNotReportedAsDone` |
| C4.6 | Pre-sanction check report for the sanction file | Designed only | PDF report in `02-arch:73,188`. No endpoint returns the decision record |
| C4.7 | Sanction date is before disbursement | Out of scope (bank's job) | Needs the disbursement date from the CBS |
| C5.1 | Advocate's verification or title opinion captured | Missing | `04-checks:50` lists "property papers" as a desk check, with no advocate opinion |
| C5.2 | Charge creation, CERSAI filing and filing date | Out of scope (bank's job) | The secured creditor files |
| C5.3 | Loan document execution and renewal tracker | Out of scope (bank's job) | Post-sanction |
| C6.1 | Release blocked until sanction conditions are met | Out of scope (bank's job) | Post-sanction. The app does not record sanction conditions |
| C6.2 | Dilution approvals | Out of scope (bank's job) | Post-sanction |
| C7.1 | Valuation report captured and its age checked | Missing | No design or code |
| C7.2 | Two-valuer rule flagged where it applies | Missing | No property value on a case. See section 5 for the thresholds |
| C7.3 | Staged or direct-to-payee disbursement | Out of scope (bank's job) | CBS |
| C8.1 | Post-disbursement visits and end-use evidence | Out of scope (bank's job) | Could be sold later as a field-visit service |
| C9.1 | Stock audit, drawing power, limit renewal | Out of scope (bank's job) | CBS and stock auditors |
| C10.1 | EWS framework, red-flagging, fraud reporting | Out of scope (bank's job) | Loan monitoring |
| C10.2 | Verification data and anomaly flags to feed EWS | Designed only | `regulatory-control-matrix.md:19` lists this as a platform control, but there is no export or anomaly flag in code |
| C11.1 | SMA and NPA classification | Out of scope (bank's job) | CBS |
| C11.2 | Recovery agent antecedents | Out of scope (bank's job) | Collections |
| C12.1 | Concurrent or credit audit, LFAR, exception register | Out of scope (bank's job) | Bank audit function |
| C12.2 | Tamper-evident trail of checks and decisions | Built+tested | `AuditService:37-81`; `DbSec.auditLogIsAppendOnlyAndTamperEvident`, `AuditChainTest` |
| C12.3 | Auditor can read files, and each PII read is logged | Built+tested | `ApplicantService:75`, `CheckRunner:297`; `Loan.piiAndResultReadsAreAuditedWithTheReader` |
| C12.4 | Audit export and off-system anchoring | Designed only | `02-arch:168,170`; not built (`services/api/README.md`) |

### 2.2 Section 3 use cases

| Ref | Use case | Status | Evidence and limits |
| --- | --- | --- | --- |
| ALL.1 | Bureau and PAN checks run for all five loan types | Built+tested (sandbox) | `Loan.bureauAndPanChecksRunForEachLoanType`. `product` is free text, so the five types behave identically |
| PER.1 | Personal: residence visit | Designed only | `04-checks:42` |
| PER.2 | Personal: employer, designation, tenure | Designed only | `04-checks:43,45-46` |
| PER.3 | Personal: salary slips and bank statements | Designed only | `04-checks:49-50` |
| PER.4 | Personal: ID proofs matched to KYC documents | Built+tested (sandbox) | PAN and Aadhaar only: C1.1, C1.2. Phone and address: C1.5, C1.6 |
| BUS.1 | Business: premises, activity, stock, staff | Designed only | `04-checks:43` |
| BUS.2 | Business: promoter defaults and wilful-default links | Built+tested (sandbox) | `RecommendationEngineTest.everyAdverseBureauAlertRejected`. One individual per case |
| BUS.3 | Business: litigation, criminal records, linked companies | Missing | The applicant model has no company or directors (`V1__core_schema.sql:26-42`) |
| BUS.4 | Business: bank statements, GST and tax returns | Designed only | `04-checks:47-49` |
| BUS.5 | Business: trade references | Designed only | `REFERENCE_TELE`, `04-checks:46` |
| BUS.6 | Business: collateral legal search and valuation | Missing | As C5.1 and C7.1 |
| HOU.1 | Housing: residence and workplace visit | Designed only | `04-checks:42-43` |
| HOU.2 | Housing: title search by empanelled advocate | Missing | As C5.1 |
| HOU.3 | Housing: technical valuation | Missing | As C7.1 |
| VEH.1 | Vehicle: RC, invoice and insurance checks | Missing | No vehicle data source or document type |
| VEH.2 | Vehicle: second-hand valuation certificate | Missing | As C7.1 |
| VEH.3 | Vehicle: residence and employment checks | Designed only | `04-checks:42-46` |
| EDU.1 | Education: institution and course evaluation | Missing | No design or code |
| EDU.2 | Education: admission letter, fees, marksheets | Missing | `04-checks:50` does not include them |
| EDU.3 | Education: co-applicant or guarantor checks | Designed only | One mention in `02-arch:62`; a case has one applicant |

## 3. Test results

Command: `cd services/api && ./gradlew test -Pintegration`, with `--continue` so all modules report. Run locally in the cloud with Docker 29.10 and Postgres 16 (Testcontainers).

| Run | Tests | Passed | Failed | Skipped |
| --- | --- | --- | --- | --- |
| `main` before changes, unit | 226 | 226 | 0 | 0 |
| `main` before changes, integration | 13 | 13 | 0 | 0 |
| With the new tests, before the fixes | 267 | 265 | **2** | 0 |
| With the fixes, unit | 233 | 233 | 0 | 0 |
| With the fixes, integration | 39 | 39 | 0 | 0 |
| **With the fixes, total** | **272** | **272** | **0** | **0** |

200 of the unit tests are repeats of one random-id test (`PiiTest.randomIdsAndHashesNeverFlagged`).

This change adds 33 tests. They cover: KYC mismatch and inactive PAN, every adverse bureau alert, the 12-month lookback, expired and wrong-purpose consent, provider not enabled, the five-attempt limit, thin files, PII-read logging, override reasons, expired and altered approvals, decision roles, suspended banks, each loan type, the KYC sandbox and CIBIL stub adapters, bank-set checks, and what happens to a case when consent is withdrawn.

## 4. Bugs found and fixed

1. **Approving an expired request returned `{"status":"DONE"}`** although nothing was sanctioned. Approving or rejecting an expired request now returns 409 `APPROVAL_EXPIRED`. The expiry is still recorded and the case still goes back to the officer. Test: `Loan.approvingAnExpiredRequestIsNotReportedAsDone`.
2. **Withdrawing consent part-way stranded the case** in `IN_PROGRESS` with nothing left to run. A case that loses a mandatory check now ends as `WITHDRAWN`, as `02-arch` section 4 describes, and its remaining checks are cancelled. Going on needs a new case with new consent. Losing only an optional check does not end the case. Tests: `Loan.withdrawalAfterPartialCompletionDoesNotStrandTheCase`, `Loan.endedCaseRunsNoFurtherChecks`, `Loan.losingOnlyAnOptionalCheckDoesNotEndTheCase`.

## 5. Regulatory claims in the PDF

**[V]** = found in the text on an RBI or India Code page, using automated page extraction on 27 Dec 2026 (some pages were cached copies from Oct-Dec 2026). Confirm wording and paragraph numbers before quoting them to a bank. **[V: secondary]** = found on a non-official site. **[GAP]** = not confirmed.

The PDF mostly cites rules for commercial banks. The app's tenants are UCBs, StCBs and DCCBs (`V1__core_schema.sql:20`), and their rules differ.

| PDF claim | Finding | Tag |
| --- | --- | --- |
| C5: CERSAI filing within 30 days, late filing condoned for a fee ("Verified") | **Looks out of date.** Act 44 of 2016 removed the 30-day words and the late-filing proviso from [SARFAESI s.23(1)](https://www.indiacode.nic.in/bitstream/123456789/2006/1/A2002-54.pdf) from 24 Jan 2020; [this annotated copy](https://indiankanoon.org/doc/49791631/) shows the struck words. Rule 5 of the 2011 Rules, which held the 30-day limit and condonation, is shown as [omitted by G.S.R. 45(E), 24 Jan 2020](https://ibclaw.in/sarfaesi-central-registry-rules-2011/) | Act: omission noted on India Code [V], struck words [V: secondary]; Rules [V: secondary]; any current deadline [GAP] |
| Effect of not filing (the PDF says priority "may be prejudiced") | Stronger than that: s.26D bars SARFAESI enforcement until the interest is registered ([commentary](https://vinodkothari.com/2022/12/cersai-beyond-sarfaesi-the-multi-faceted-effects-of-security-interest-registration/)) | [V: secondary] |
| C11: NPA when a term loan is more than 90 days overdue | Same for UCBs: [UCB IRAC Directions 2025](https://www.rbi.org.in/Scripts/NotificationUser.aspx?Id=13019&Mode=0), para 34 | [V] |
| C11: SMA-0, SMA-1 and SMA-2 bands | Correct for UCB term loans. For cash credit and overdraft there is **no SMA-0**, and the test is balance above limit or drawing power: [UCB Stressed Assets Directions 2025](https://www.rbi.org.in/Scripts/NotificationUser.aspx?Id=13018&Mode=0), para 10 | [V] |
| C7: no two-valuer rule for banks; number of valuers is Board policy | **Wrong for UCBs and rural co-op banks.** Two independent valuation reports are needed for property valued at Rs 50 crore or more: [UCB Credit Risk Directions 2025](https://rbi.org.in/Scripts/NotificationUser.aspx?Id=13025&Mode=0), para 44(3); [Rural Co-op Banks](https://www.rbi.org.in/Scripts/NotificationUser.aspx?Id=12999&Mode=0), para 18(3) | [V] |
| C7: HFC two-valuer rule for Rs 50 lakh to below Rs 75 lakh | Could not open the valuation paragraph of the HFC Directions | [GAP] |
| C7: three-year valuation validity is not an RBI rule | Partly wrong. For UCB NPAs of Rs 10 lakh and above, collateral is valued once in three years: UCB IRAC Directions, para 62(3). No such rule found for new loans | [V] for NPAs |
| C12: LFAR under the Statutory Audit Directions 2026 | True for [commercial banks](https://www.rbi.org.in/Scripts/NotificationUser.aspx?Id=13639&Mode=0), paras 34-37. **LFAR is not mentioned** in the [UCB Statutory Audit Directions 2026](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=13612). Whether another instrument requires it for UCBs is unconfirmed | [V]; UCB duty [GAP] |
| C10: EWS and red-flagged account framework | For UCBs the EWS chapter applies to Tier 3 and 4 only, and I did not find the term "Red Flagged Account": [UCB Fraud Risk Directions 2026](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=13614), para 12. Fraud is reported to RBI within 14 days of classification, para 41 | [V] |
| C3: borrower declaration of other loans | Not found for UCBs. Instead the bank must get a **no-objection certificate from the existing lender**: UCB Credit Risk Directions, para 18 | [V]; the declaration [GAP] |
| C4: delegated sanction powers | UCB boards must delegate specific powers and have breaches reported: UCB Credit Risk Directions, para 24 | [V] |
| C8: end-use monitoring | Required for UCBs, and not by relying only on CA certificates: UCB Credit Risk Directions, paras 30 and 33 | [V] |
| C1: KYC, sanctions screening, periodic update | Screening para 16(9), PAN verification para 16(10), high-risk update every two years para 41: [UCB KYC Directions 2025](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=13014) | [V] |
| C2: due diligence covers the provider's staff and sub-contractors | UCB Outsourcing Directions 2025, para 54(vi); credit sanction and KYC compliance cannot be outsourced, para 15 ([copy](https://taxguru.in/rbi/rbi-urban-co-operative-banks-managing-risks-outsourcing-directions-2025.html)) | [V: secondary] |
| C11: recovery agent antecedent checks | Not found in the part of the UCB text I could read | [GAP] |
| C2: SBI tender requires police verification of agency staff | One bank's tender term, not regulation. Tender not checked | [GAP] |

### Contradictions and errors inside the PDF

1. **Late CERSAI filing has two severities.** The 2F severity table says Medium (filed late but within the condonation window). The 2F exception table and template B1 say High. If the filing deadline was removed, both need rewriting.
2. **Stale valuation has two severities**: Medium in the 2F severity table, "Medium to High" in the exception table.
3. **Three-year valuation is treated as an audit test in sections 2, 2A and 2B**, while 2C calls it a bank checklist practice and 2E says to use the bank's own policy.
4. **C12 has nobody Responsible in the RACI (2D)**, only an Accountable party.
5. **C2 makes the third-party agency Responsible for a control that vets the agency itself.**
6. **Template B2 gives the action to the Regional Head**, but 2F assigns High exceptions to the Chief Credit Officer and Head of Risk.
7. **SMA-0 is applied to every loan**, although the glossary and C9 cover cash credit, which has no SMA-0.
8. **The vehicle checklist of "13 items" is never listed**, so it cannot be tested.

### Correction needed in our own matrix

`regulatory-control-matrix.md` lists anomaly flags, audit export, a retention engine and crypto-shredding as platform controls (rows 1, 4 and 8). None is built. Mark them as planned before a bank sees that document.

## 6. Top 10 gaps, ranked by risk

Ranking is my judgement: first what could lead to a wrong sanction, then what blocks go-live, then audit exposure.

| # | Gap | Why it matters | Rows |
| --- | --- | --- | --- |
| 1 | **Fixed in this PR: the officer chose the checks, and skipping one was not flagged.** A synthetic borrower with a suit filed got `APPROVE`, `ALL_CHECKS_CLEAR` when the bureau check was left out. Now the bank sets the checks for each loan type, with a second administrator approving | **Still to do:** each bank must set its list. Until it sets one, clear results give `REFER` with `NO_CHECK_POLICY`, never `APPROVE` | C3.7, C4.3 |
| 2 | **No real bureau, KYC, Aadhaar or AA connection** | No live borrower can be verified; production banks are blocked from the sandbox adapters | C3.2, C1.1, C1.2 |
| 3 | **No sanction limits by amount or product** | Any sanction authority can approve any loan, and the case does not even hold the amount | C4.2 |
| 4 | **No sanctions, watch-list or AML screening** | RBI requires it of UCBs, and it is not in our design | C1.7 |
| 5 | **No field visit with geo-tag, photo and quality review** | This is the service Astute and PAMAC sell. Fake visits are the PDF's High-severity C2 case | C2.1-C2.5 |
| 6 | **No income, repayment or other-loan check** | Inflated income and undisclosed loans go unseen | C3.3-C3.6, C3.8 |
| 7 | **No collateral checks: title, valuation, RC, invoice, insurance** | Housing, vehicle and secured business loans are not covered | C5.1, C7.1, C7.2, HOU, VEH |
| 8 | **One individual per case: no co-applicant, guarantor, company or director** | Education and business loans cannot be modelled | BUS.3, EDU.1-EDU.3 |
| 9 | **A bureau timeout strands the case.** It sets `OUTCOME_UNKNOWN`, and nothing can reconcile it | A case where that check is mandatory can never be decided | C3.9 |
| 10 | **No sanction-file report, audit export or outside copy of the audit trail** | The bank cannot hand an inspector the evidence | C4.6, C10.2, C12.4 |

Gap 1 is covered by `Loan.clearResultsAreReferredWhileTheBankHasNoPolicy` and `Loan.officerCannotSkipOrDowngradeARequiredCheck`.
