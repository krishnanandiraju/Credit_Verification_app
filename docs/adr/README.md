# Architecture decision records

One file per decision, `NNNN-short-title.md`, with Context, Decision, Consequences, Status. Decisions below are proposed in `docs/architecture/01-tech-stack.md` and become ADRs once confirmed.

| ADR | Decision | Status |
| --- | --- | --- |
| [0001](0001-java-spring-modular-monolith.md) | Backend: Java 21 + Spring Boot modular monolith | Accepted |
| [0002](0002-cloud-hosting.md) | Cloud hosting (AWS Mumbai + Hyderabad recommended) | On hold; code stays cloud-agnostic |
| [0003](0003-kubernetes-runtime.md) | Runtime: Kubernetes + Helm (chart built); managed K8s later | Accepted |
| [0004](0004-tenancy-rls.md) | Tenancy: pooled with Postgres RLS + per-tenant keys, silo option | Accepted as built |
| [0005](0005-no-full-aadhaar.md) | v1 does not store full Aadhaar numbers | Accepted |
| [0006](0006-keycloak-identity.md) | Identity: self-hosted Keycloak, realm per bank, MFA mandatory | Accepted (local); prod setup pending |
| [0007](0007-first-bureau.md) | First real bureau: the pilot bank's own bureau; CIBIL stub meanwhile | Proposed |
| [0008](0008-encrypted-provider-credentials.md) | Provider credentials encrypted in the database until a secret store is chosen | Proposed |
| [0008](0008-own-credit-report.md) | Own credit report: separate consumer tenant, never shared with banks, deleted after six months | Proposed |
