# Regulatory control matrix

Status: **DRAFT, not legal advice.** Maps each regulation to what the platform does and where. A lawyer or compliance consultant familiar with co-op banks should review before anything here goes into a contract or bank due-diligence pack.

Tags: **[V]** checked this session (source below; "secondary" = law-firm/news commentary, not the primary text), **[K]** background knowledge, not re-checked, **[A]** my design choice, **[GAP]** couldn't confirm.

## 1. Who is regulated

- The **bank** is the regulated entity (RBI + NABARD for rural co-ops + state RCS), the CIC member, the DPDP Data Fiduciary and the FIU on Account Aggregator. [K]
- **We** are its technology/outsourced service provider and DPDP Data Processor. Obligations reach us mainly through the bank's contract, plus direct duties under CERT-In directions and the IT Act. [K]

## 2. Matrix

| # | Instrument | Applies to | Requirement (summary) | Platform control | Tag |
| --- | --- | --- | --- | --- | --- |
| 1 | RBI UCBs – Managing Risks in Outsourcing Directions, 2025 (28 Nov 2025) | All UCBs; IT-outsourcing chapter (Ch. IV + IT parts of Ch. II) only Tier 3–4 | Board policy, due diligence, contract clauses, audit and RBI inspection access, BCP, sub-contracting control, exit | Due-diligence pack, MSA clause list, audit export, DR drills, sub-processor register, exit export | [V] |
| 2 | RBI Outsourcing of IT Services Directions, 2023 (10 Apr 2023) | Addressed to UCBs among others; relationship with the 2025 UCB directions not confirmed | Same themes for IT outsourcing, cloud, SOC | Same as above | [V] scope overlap [GAP] |
| 3 | RBI Rural Co-op Banks – Managing Risks in Outsourcing Directions (Nov 2025) | StCBs, DCCBs | Outsourcing controls, accountability for vendor conduct | Same as above | [V: research doc] |
| 4 | RBI UCB Fraud Risk Management Directions (Jul 2026) | UCBs | EWS, accountability of third parties | Structured, exportable check data; anomaly flags; vendor liability clause support | [V: research doc] |
| 5 | Comprehensive Cyber Security Framework for UCBs – Graded Approach (31 Dec 2019) and Basic Framework (2018) | UCBs, by level | Baseline controls: access, patching, logging, VAPT, SOC, incident reporting | ISO 27001-aligned ISMS, VAPT cadence, per-bank SOC feed, incident runbook | [V: still referenced in 2025 directions] |
| 6 | RBI Digital Banking Channels Authorisation Directions, 2025 (from 1 Jan 2026) | Banks incl. UCBs | Extends parts of the IT Governance MD to UCBs | Same ISMS; confirm whether a staff-facing verification tool falls in scope | [V] applicability to us [GAP] |
| 7 | CERT-In Directions, 28 Apr 2022 (IT Act s.70B) | Us directly, and banks | Report specified incidents in 6 h; logs kept in India for rolling 180 days; time sync to government NTP | Incident runbook, 180-day+ in-India log retention, chrony to NIC/NPL | [V: secondary] |
| 8 | DPDP Act 2023 + DPDP Rules 2025 (notified mid-Nov 2025; most duties ~18 months later, ~May 2027) | Bank as Fiduciary, us as Processor | Notice, consent, purpose limitation, security safeguards, breach intimation + 72 h detailed report, erasure, processor under contract | Consent ledger, notice versions, purpose-scoped checks, retention engine, crypto-shredding, breach runbook | [V: secondary; exact effective date 13 vs 14 May 2027 unclear] |
| 9 | Credit Information Companies (Regulation) Act 2005 + CIC Rules/Regulations 2006 | Bank as specified user/member; CICs | Credit info used only for permitted purposes, kept confidential, accuracy and grievance duties | Purpose on every pull, per-bank creds, raw report encrypted, access logged, no cross-bank reuse of reports | [K] |
| 10 | RBI CICs – Managing Risks in Outsourcing Directions, 2025 (28 Nov 2025) | CICs | CIC's own outsourcing; relevant if bureaus treat our platform as their service provider | Be ready for bureau due diligence | [V] relevance to members' TSPs [GAP] |
| 11 | RBI rules on CIC membership for co-op banks | Co-op banks | Co-op banks must be members of all CICs | Multi-bureau adapters | [V: research doc says circular exists, not read] [GAP] |
| 12 | Aadhaar Act 2016 s.29 + Authentication Regulations; UIDAI Circular 14 of 2025 (18 Jul 2025) on HSM/ADV; ADV FAQs (3 Nov 2025) | AUA/KUA and sub-AUA/sub-KUA | Only licensed entities do auth/eKYC; Aadhaar number only in ADV with random reference key (not a hash); AES-256+; HSM; sub-entities need logical isolation and own keys | v1: no full Aadhaar storage; use bank's/StCB's AUA-KUA; if stored later, ADV module with HSM per tenant | [V] |
| 13 | UIDAI framework for co-op banks (Sep 2025) | StCBs as AUA/KUA, DCCBs via StCB | Access route for Aadhaar | Adapter for StCB-provided AUA/KUA | [V: research doc] |
| 14 | RBI Master Direction – KYC, 2016 (as amended) | Banks | CDD, OVDs, V-CIP rules, record retention 5 years | KYC checks produce evidence; V-CIP is phase 2 and must meet MD's V-CIP section | [K] |
| 15 | PMLA 2002 + Rules | Banks | Record keeping 5 years | Retention defaults | [K] |
| 16 | RBI NBFC-AA Master Direction 2016 + ReBIT AA specs | AAs; FIUs must be regulated entities | Consent artefact, encrypted FI data, purpose codes | Bank is FIU; we act as TSP; store artefact; decrypt with tenant keys | [K] |
| 17 | TRAI TCCCPR 2018 (DLT) | SMS senders | Registered headers and templates | OTP/notification templates registered per bank | [K] |
| 18 | IT Act 2000 s.43A / SPDI Rules 2011 | Body corporates | Reasonable security practices (ISO 27001 cited) | ISO 27001 ISMS | [K]; DPDP Act repeals s.43A when fully in force [K] |
| 19 | Data localisation | — | No single blanket rule for credit data found; driven by RBI outsourcing (data access for RBI), CERT-In logs in India, and bank policy. RBI 2018 payment-data localisation does not directly cover this data | All data, logs, backups in Indian regions only (SCP-enforced) | [A] on conservative reading; [GAP] for a specific mandate |
| 20 | Cloud empanelment | — | Banks commonly prefer MeitY-empanelled CSPs | Choose empanelled CSP and region | [K] |

## 3. Sources checked this session (28 Nov 2026)

- [RBI – UCBs Managing Risks in Outsourcing Directions, 2025 (PDF)](https://website.rbi.org.in/documents/d/rbi/ucbs-outsourcing-risk-27-11-2025-1904)
- [RBI – Outsourcing of IT Services Directions, 2023](https://www.rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12486)
- [RBI – Master Directions list (2025 directions)](https://rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=13012)
- [RBI – CICs Managing Risks in Outsourcing Directions, 2025](https://rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12925)
- [RBI – draft directions for CICs, cyber security and third parties](https://rbi.org.in/Scripts/BS_ViewREwiseDraftDirections.aspx?id=308)
- [UIDAI – Circular No. 14 of 2025 (HSM, ADV hosting)](https://uidai.gov.in/images/Circular-No.14_of-2025.pdf)
- [UIDAI – ADV FAQs, 3 Nov 2025](https://www.uidai.gov.in/images/FAQs_Aadhaar_Data_Vault_03112025_v10.pdf)
- [UIDAI – Reference key circular](https://www.uidai.gov.in/images/54Circular_for_Reference_Key.pdf)
- [PIB – DPDP Rules 2025 document](https://static.pib.gov.in/WriteReadData/specificdocs/documents/2025/nov/doc20251117695301.pdf)
- [India Briefing – DPDP Rules 2025 summary](https://www.india-briefing.com/news/dpdp-rules-2025-india-data-protection-law-compliance-40769.html) (secondary)
- [Khaitan & Co – CERT-In directions note](https://khaitanco.com/sites/default/files/2022-04/Ergo_30042022.pdf) (secondary)
- [Internet Society – CERT-In directions brief](https://www.internetsociety.org/wp-content/uploads/2022/06/IIB-India-CERT-In-Directions-2022.pdf) (secondary)
- Prior research doc: `docs/research/coop-bank-verification-research.md`

I relied on search summaries for these, not a full read of each primary text. Before a bank due-diligence pack, read rows 1, 2, 7, 8 and 12 in full.
