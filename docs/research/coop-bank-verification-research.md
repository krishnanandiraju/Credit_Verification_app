# Co-op Bank Verification: Customer Needs & Vendor Research

Nov 27, 2026 · @Krishnamohan

## Summary

Co-op banks need a single, auditable verification layer (bureau + digital KYC + field visit) that fits RBI's new outsourcing and fraud directions and works for small, low-tech banks. Today that need is split across field agencies (Astute, PAMAC type) and API vendors, which is the gap to target.

- **Market:** 1,457 UCBs (Mar 2025) with Rs 3.70 lakh crore advances, plus 34 StCBs and 351 DCCBs. \[S\]
- **Regulatory pull:** RCB outsourcing directions (Nov 2025) and UCB fraud directions (Jul 2026) make banks accountable for vendor conduct, data and audit trails. \[S\]
- **Vendor pain points:** no public reviews or complaints about Astute or PAMAC were found. The pain-point list is built from tender terms and RBI rules, so treat it as hypotheses to validate in interviews. \[I\]

**Legend:** \[S\] = sourced, link in Sources. \[I\] = inferred by me from sourced facts or domain knowledge; not verified. \[G\] = gap, could not find.

## Customer segment

The buyer is the credit/loans head and CEO of a mid-to-large co-op bank; Tier 3-4 UCBs and StCBs are the first wedge because they hold most of the loan book. \[I\]

| Segment | Count | Key facts | Tag |
| --- | --- | --- | --- |
| Urban co-op banks (UCBs) | 1,457 (Mar 2025) | Deposits Rs 5.84 lakh cr, advances Rs 3.70 lakh cr, credit growth 6.7%, CD ratio 63.3%, CRAR 18.0% | \[S\] |
| UCB Tier 3 + Tier 4 | under 6% of UCBs | Over half of UCB deposits, advances and assets; top 57 UCBs = 53.9% of advances | \[S\] |
| UCB Tier 1 | 57.5% of UCBs | Small, low volume; likely price-sensitive, need a shared/hosted model | \[S\] count, \[I\] needs |
| State co-op banks (StCBs) | 34 | Registered with UIDAI as AUA/KUA for Aadhaar; DCCBs ride on their StCB's infra | \[S\] |
| District central co-op banks (DCCBs) | 351 | Mostly agri/rural; 138 RCBs signed with Sahakar Sarathi for shared tech | \[S\] |
| PACS | \[G\] | Not a direct buyer; reached via DCCBs | \[I\] |

Sector is consolidating: 163 UCB mergers since 2004-05, 8 licences cancelled in FY25. \[S\] Fewer, larger banks favour a platform sale over per-branch deals. \[I\]

## Customer needs

Banks need verification that cuts fraud risk and survives an RBI/NABARD inspection, with the bank keeping the credit decision. RBI bars outsourcing credit sanction and KYC compliance, so the product supplies evidence, not decisions. \[S\]

| Need | Driver | Tag |
| --- | --- | --- |
| Residence, office, business and phone verification with GPS-tagged photos | Standard CPV scope in bank tenders (IOB 2023) | \[S\] |
| Income checks: 3 months' salary slips, Form 16, 3 years' ITR | IOB tender scope | \[S\] |
| 48-hour TAT, daily MIS of cases and TAT | IOB tender; 25% fee penalty per day late | \[S\] |
| Bureau pull from all CICs | Co-op banks must be CIC members (RBI circular exists, not read) | \[G\] detail |
| Aadhaar eKYC, PAN, Voter ID, DL checks | Tender asks for these licences; UIDAI co-op framework (Sep 2025) | \[S\] |
| Vendor audit trail, SLA, data isolation, breach notice to RBI/NABARD | RCB outsourcing directions, Nov 2025 (paras 13, 20, 24, 30, 33) | \[S\] |
| Grievance redress within 30 days, bank stays accountable | Same directions, paras 46-47 | \[S\] |
| Early-warning signals and accountability of third parties for fraud | UCB fraud directions, Jul 2026 (paras 12-22, 30) | \[S\] |
| Agent vetting: police verification, ID cards, biometric check | IOB tender | \[S\] |
| Simple UI, hosted, low IT burden; works without CBS integration | Thin IT teams, regulator relies on onsite audits | \[S\] signal, \[I\] need |
| Regional-language field reports and rural reach | Rural/semi-urban borrowers; extra TAT allowed in tenders | \[I\] |
| Per-case pricing, charge recoverable from borrower | IOB rate structure | \[S\] |
| Fit with Sahakar DigiLoan (NUCFDC) and Sahakar Sarathi | Shared platforms now going live (Jun 2026) | \[S\] exists, \[I\] need |

## Vendor pain points

I found no public reviews, complaints or case studies naming Astute or PAMAC; PAMAC's LinkedIn page was blocked and no Astute site came up. \[G\] Every pain point below is a hypothesis, ranked by how strongly tender terms and RBI rules suggest it exists. Validate each in client interviews.

| # | Likely pain point | Evidence it exists | Tag |
| --- | --- | --- | --- |
| 1 | Agent collusion or fake visits ("desk" reports) | Tenders carry penalties for collusion and manipulation; mandate GPS photos and 2 field attempts | \[I\] from \[S\] |
| 2 | TAT slips, worst in rural areas | 25%/day delay penalty; extra 24 h allowed for rural income checks | \[I\] from \[S\] |
| 3 | Field, digital KYC and bureau are separate vendors and portals | Field agencies sell CPV; API firms (AuthBridge, Bureau.id) sell checks; few combine both | \[I\] |
| 4 | Reports are PDFs/Excel, not data the bank can analyse or feed into EWS | Fraud directions now require EWS analytics | \[I\] |
| 5 | Weak audit trail for RBI/NABARD inspection | Outsourcing directions require audit rights, annual audits, record access | \[I\] |
| 6 | Data leakage risk; customer data on agents' phones | Tenders demand data isolation, return in 24 h, no subcontracting | \[I\] |
| 7 | Uneven quality across subcontracted local agents | Prior written approval needed for subcontractors | \[I\] |
| 8 | Opaque per-case pricing with distance-based extras | Tender rates tiered by km band | \[I\] |
| 9 | No accountability when a loan turns fraudulent | Fraud directions let banks add vendor liability clauses | \[I\] |
| 10 | Built for large banks; small co-ops get low priority | Pure inference; no data | \[I\] |

**Better prompt for next round:** "For each of Astute and PAMAC, list their co-op bank clients, pricing per CPV case, TAT, coverage and top 3 complaints, from the client's own experience." Your client has this first-hand and no web source does.

## Integration landscape

All the digital rails exist; the hard part for co-op banks is access (licences, AUA/KUA, FIU onboarding) which a platform can provide once for many banks. Rows tagged \[I\] are from general knowledge, not pages fetched this session.

| Layer | Options | Access route for co-op banks | Tag |
| --- | --- | --- | --- |
| Credit bureaus | TransUnion CIBIL, Experian, Equifax, CRIF High Mark | Bank is the CIC member; platform pulls via bank's credentials | \[I\] |
| Aadhaar eKYC / auth | UIDAI | StCBs are AUA/KUA; DCCBs use StCB infra (Sep 2025 framework) | \[S\] |
| Account Aggregator | Sahamati ecosystem AAs | Bank registers as FIU; NABARD pushed \~400 co-op banks onto AA with 40 TSPs (2023) | \[S\] |
| PAN, Voter ID, DL, passport | NSDL/Protean, govt sources via API vendors | API vendors (Verifacts is NSDL-empanelled) | \[S\] |
| GST, ITR, bank statements | GSTN via GSPs, AA, statement analysers | API vendors (AuthBridge, Bureau.id list these) | \[S\] |
| Video KYC, liveness, face match | Vendor SDKs | API vendors | \[S\] listed |
| Field verification (CPV) | Own agent network or partner agencies, mobile app, GPS photos | Build app + partner network | \[S\] tender terms |
| Lending platform | Sahakar DigiLoan (NUCFDC), bank CBS/LOS | Integrate as a verification module; first UCB live Jun 2026 | \[S\] |
| Property / legal | Valuers, advocates, title search | Third-party professionals named in fraud directions | \[S\] |

Open: DigiLoan's partner/API model and whether NUCFDC already has a verification vendor. \[G\]

## Competitor feature map

No peer found combines field CPV, digital KYC, bureau and co-op specific compliance in one product; that combination is the opening. \[I\] Astute and PAMAC columns are blank because nothing public could be verified. Y = stated on their page; ? = not stated or not found.

| Capability | Astute | PAMAC | [AuthBridge](https://authbridge.com/industries/banking/bgv/) | [Manipal Business Solutions](https://manipalbusinesssolutions.com/field-verification-services) | [Verifacts](https://verifacts.co.in/customer-verification/) | [Bureau.id](https://docs.bureau.id/docs/overview-2) |
| --- | --- | --- | --- | --- | --- | --- |
| Field CPV (residence/office) | ? | ? | Y | Y | ? | ? |
| Agent app, geotagging | ? | ? | Y | Y | ? | ? |
| Real-time client dashboard | ? | ? | Y | Y | Y | ? |
| PAN / Aadhaar / ID APIs | ? | ? | Y | ? | Y | ? |
| Bureau report | ? | ? | Y (Experian) | ? | ? | Y |
| Bank statement analysis | ? | ? | Y | ? | Y | Y |
| Business / GST checks | ? | ? | ? | ? | ? | Y |
| Property verification | ? | ? | ? | Y | ? | ? |
| Published price | ? | ? | No | No | Address from Rs 550 | No |
| Co-op bank focus | ? | ? | No | No | No | No |

To fill: get Astute and PAMAC brochures or a client's rate card and SLA. Also worth adding: other CPV agencies that bid in co-op and PSU bank tenders. \[G\]

## Opportunity and next steps

Position as a compliance-first verification platform for co-op banks: one order triggers bureau, KYC/AA and a GPS-proven field visit, with an inspection-ready audit trail. \[I\]

**Open questions for the client (needed before BRD):**

- [ ] Which banks do Astute and PAMAC serve today, and at what price per CPV case?
- [ ] Current TAT and the top 3 complaints with each vendor
- [ ] Target first: UCBs (Tier 3-4) or StCBs/DCCBs?
- [ ] Own field-agent network, or aggregate existing local agencies?
- [ ] Any committed pilot bank, and its CBS/LOS?

**Primary research plan \[I\]:** interview 8-10 credit heads (4 UCB Tier 3-4, 2 Tier 1-2, 2-4 DCCB/StCB); collect 3-5 recent co-op bank FI/CPV tenders; ask NUCFDC about DigiLoan vendor integration.

## Sources

All opened on 27 Nov 2026.

- [Business Standard: UCBs decline to 1,457 in FY25](https://www.business-standard.com/industry/banking/ucbs-decline-to-1457-in-fy25-125122901022_1.html)
- [Indian Cooperative: RBI Trend and Progress 2024-25 UCB figures](https://www.indiancooperative.com/featured/good-news-rbi-notes-strong-growth-and-rising-credit-in-ucbs/)
- [Business Standard: irregularities persist in UCBs](https://www.business-standard.com/finance/news/cracks-in-co-ops-irregularities-persist-in-ucbs-despite-rbi-interventions-125022501374_1.html)
- [RBI: RCB Managing Risks in Outsourcing Directions, 2025](https://rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12986)
- [RBI: UCB Fraud Risk Management Directions, 2026](https://rbi.org.in/ScriptS/BS_ViewMasDirections.aspx?id=13614)
- [PIB: UIDAI framework for co-op banks, Sep 2025](https://www.pib.gov.in/PressReleasePage.aspx?PRID=2168482)
- [Sahamati: NABARD and TSPs on AA for co-op banks](https://sahamati.org.in/events/sahamati-enbales-a-meeting-of-nabard-with-member-tsps/)
- [Indian Cooperative: first UCB live on Sahakar DigiLoan](https://www.indiancooperative.com/from-states/udaipur-mahila-bank-first-to-launch-nucfdcs-sahakar-digiloan/)
- [Indian Cooperative: 138 RCBs join Sahakar Sarathi](https://www.indiancooperative.com/co-op-news-snippets/138-rcbs-join-sah-sarathi-to-drive-digital-transformation/)
- [IOB verification agency tender, Mar 2023](https://www.iob.in/Upload/Tender/IOB3142023115619AM_ADV001202223VerificationAgency.pdf)
- Vendor pages linked in the feature map

Not read (blocked or redirected): RBI circular on co-op bank CIC membership, PAMAC LinkedIn.
