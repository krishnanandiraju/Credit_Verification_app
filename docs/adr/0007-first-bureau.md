# ADR-0007: First real bureau adapter

Status: **Proposed** (2026-11-28). Owner asked for "whichever bureau's API is easiest to integrate".

Finding: none of TransUnion CIBIL, Experian, Equifax or CRIF High Mark publish a public member API specification that we could find; specs come with the member onboarding kit. A web search on 2026-11-28 only surfaced third-party aggregators (e.g. Surepass, Decentro, FinBox) that resell bureau pulls with public docs. **Unverified**: whether any bureau has a public developer portal we missed.

**Update 2026-12-27:** we had missed one. TransUnion CIBIL has an API portal, https://apimarketplace.transunioncibil.com, with specifications and synthetic test data. Access needs an invitation from the member's CIBIL account manager, and UAT and production need IP whitelisting and a certificate. The adapter stays a stub until a member bank gets us in.

Decision (proposed): keep a provisional `CibilBureauAdapter` (largest consumer coverage [K, unverified for co-op segment]) that never sends a request and fails with `NOT_CONFIGURED`. Pick the real first bureau as whichever the pilot bank is already a member of, because the call must run on the bank's own membership.

Rejected for v1: aggregators. Easiest docs, but the borrower's data and the enquiry go through another processor, which needs its own DPDP processor agreement and bank due diligence, and the bureau sees the aggregator, not the bank, as the user. Revisit only if a bank asks for it.
