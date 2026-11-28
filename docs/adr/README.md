# Architecture decision records

One file per decision, `NNNN-short-title.md`, with Context, Decision, Consequences, Status. Decisions below are proposed in `docs/architecture/01-tech-stack.md` and become ADRs once confirmed.

| ADR | Decision | Status |
| --- | --- | --- |
| 0001 | Backend: Java 21 + Spring Boot modular monolith | Proposed |
| 0002 | Cloud: AWS Mumbai primary, Hyderabad DR, India-only by SCP | Proposed |
| 0003 | Runtime: managed Kubernetes, Helm charts portable to bank DC | Proposed |
| 0004 | Tenancy: pooled with Postgres RLS + per-tenant keys, silo option | Proposed |
| 0005 | v1 does not store full Aadhaar numbers | Proposed |
| 0006 | Identity: self-hosted Keycloak, realm per bank, MFA mandatory | Proposed |
