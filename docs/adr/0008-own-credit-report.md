# ADR-0008: A person downloading their own credit report

Status: Proposed (built with a sandbox bureau; no real bureau connected)

## Context

A person should be able to sign in, consent, and download their own credit report, as consumer credit-score apps offer.

This is not a bank enquiry. We would hold the report as the person's authorised representative. The [RBI (Credit Information Companies) Directions, 2025](https://rbi.org.in/Scripts/BS_ViewMasDirections.aspx?id=12926), para 24, sets the terms for entities that are not Specified Users:

- use only for the purpose agreed with the individual, with prior written consent
- no passing on, selling or reselling to any other person
- stored for at most six months, or less if the purpose ends or consent is withdrawn
- processed and stored in India
- due diligence by the bureau first, then a yearly IS audit by a CISA-certified auditor

Read by Claude through a text extraction of the published copies, not by a lawyer.

## Decision

1. Own reports live in a separate `CONSUMER` tenant (our company), in their own table. A row-level security policy refuses them in a bank tenant. There is no route from here into a loan case.
2. Only the signed-in person can read a report. Staff roles cannot, even in the same tenant.
3. Consent wording is versioned and its hash stored. Delete withdraws consent and wipes the data at once. An hourly job wipes reports at six months; expired reports are never served even if the job is late.
4. The bureau sends the OTP to the mobile number on its own file, so knowing someone's PAN is not enough.
5. At most three requests a day per person and per PAN.
6. `ConsumerBureauAdapter` is separate from `BureauAdapter`. Its two-step shape is an assumption until a bureau shares its consumer API.

## Consequences

- An own-report download cannot double as a bank's pre-check. A bank needs its own bureau enquiry.
- Before real use: a bureau contract, approved consent wording, legal review, the IS audit, Indian hosting, a production key store, and a decision on how the public signs up and signs in (the local realm uses a password and one seeded user).
- Until then, people can get a real report directly: each bureau must give one free full report per calendar year (para 21(7)). The page links to CIBIL and Experian.
