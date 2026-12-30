# 01 · Tech stack proposal

Status: **PROPOSED, awaiting confirmation.** Nothing below is built yet. Items marked ❓ are decisions for you; my recommendation is listed first.

Tags used across `docs/`:
- **[V]** checked this session against a web source (link in `docs/compliance/regulatory-control-matrix.md`). Secondary sources are noted as such.
- **[K]** from my background knowledge, not re-checked this session. Treat as likely but verify.
- **[A]** my assumption or design choice.
- **[VENDOR]** needs a vendor contract, credentials, sandbox or onboarding kit before it can be built or tested for real.

## 1. Guiding constraints

1. Every byte of customer data, logs and backups stays in India. [A, driven by RBI outsourcing + CERT-In log rule [V]]
2. The bank stays the regulated entity and the decision maker; we are its technology service provider. [V: research doc]
3. Banks will run IS audits on us and some will ask for an on-prem or private-cloud install. So the stack must be portable, boring and auditable. [A]
4. Small team, so one backend language, one database, few moving parts. [A]

## 2. Summary table

| Layer | Recommendation | Alternatives considered | Why |
| --- | --- | --- | --- |
| Backend language ❓ | **Java 21 (LTS) + Spring Boot 3.x** | TypeScript/NestJS; .NET 8 | Bureau and UIDAI/ASA SDKs, XML-DSig, PKCS#11 (HSM) and BouncyCastle (AA ECDH/X25519) are first-class in Java. Bank IT auditors know it. [K] |
| Backend shape | **Modular monolith** (Spring Modulith), one deployable, strict module boundaries | Microservices | Fewer network hops to secure and audit; can split the bureau/adapter module later. [A] |
| Build | Gradle (Kotlin DSL), multi-project: `core`, one sub-project per adapter | Maven | Adapters compile and test in isolation. [A] |
| API | REST + OpenAPI 3.1 (springdoc), JSON; webhooks out, HMAC-signed | GraphQL | Simpler to pen-test and to give banks/LOS vendors. [A] |
| Frontend (**superseded by [ADR-0010](../adr/0010-carbon-web-components.md): Carbon Web Components, Lit, Vite**) | **React 19 + TypeScript + Vite**, TanStack Query/Router, react-hook-form + zod, i18next (English, Hindi, Marathi, Gujarati, Kannada, Tamil, Telugu first) | Angular | Prototype screens port directly. [A] |
| UI kit (**superseded by ADR-0010: IBM Carbon**) | Own component library on Radix primitives + Tailwind; WCAG 2.1 AA | MUI | Bank-branded white-label per tenant. [A] |
| Field agent app (phase 2) | **Native Android (Kotlin)** with Play Integrity, mock-location detection, camera-only capture | React Native, Flutter | Anti-spoofing and offline sync are easier native; agents are almost all on Android. [A] |
| Database | **PostgreSQL 16**, row-level security on `tenant_id`, pgcrypto not used for keys (app-level envelope encryption instead) | MySQL, Oracle | RLS, JSONB for raw bureau payloads, mature managed offerings in Indian regions. [K] |
| Migrations | Flyway | Liquibase | Plain SQL, reviewable. [A] |
| Jobs / workflow | **Transactional outbox + db-scheduler (Postgres-backed queue)** for v1; Temporal later if case workflows grow | Temporal now, Kafka | No extra cluster to run and audit in v1. [A] |
| Cache / rate limit | Redis 7 (no PII stored in it) | — | Session revocation lists, per-bureau rate limits. [A] |
| Object storage | S3-compatible, SSE-KMS per tenant key, **Object Lock (WORM)** for audit exports and bureau raw reports | — | Tamper-evidence for inspection. [K] |
| Identity | **Keycloak** (self-hosted, in India), one realm per bank, OIDC to the app, SAML/OIDC federation to the bank's AD if it has one, TOTP/WebAuthn MFA mandatory | Auth0/Okta | Foreign SaaS IdP would put staff identities and logs outside India. [A] |
| Secrets & keys | Cloud **KMS** (per-tenant CMK) + **HSM** (CloudHSM or equivalent, FIPS 140-2 L3) for Aadhaar vault and signing keys; app-level envelope encryption | HashiCorp Vault Enterprise | UIDAI requires HSM for Aadhaar keys [V]. KMS is enough for the rest. |
| Observability | OpenTelemetry → Prometheus + Grafana, Loki for logs, Tempo for traces; all self-hosted in-region | Datadog/New Relic | Foreign SaaS APM would ship logs abroad. [A] |
| SIEM / SOC | Wazuh (or bank-mandated SIEM) + cloud-native threat detection; syslog/CEF export to each bank's SOC | — | Banks expect to receive security events about their tenant. [A] |
| Infra as code | **Terraform** + Helm | Pulumi | You already have both installed. |
| Runtime ❓ | **Kubernetes (managed: EKS/AKS)** | ECS Fargate / App Service | Same Helm charts run in a bank's DC or an Indian CSP for on-prem deals. [A] |
| CI/CD | GitHub Actions with OIDC to cloud (no long-lived keys); Argo CD for deploy | Jenkins | Repo is on GitHub already. |
| Supply chain | Renovate, OSV-Scanner, Semgrep + CodeQL (SAST), Trivy (image/IaC), Syft SBOM (CycloneDX), cosign signatures, ZAP (DAST) on UAT | — | Evidence pack for VAPT and IS audit. [A] |
| Testing | JUnit 5, Testcontainers (real Postgres/Keycloak), WireMock for vendor APIs, Pact for adapter contracts, Playwright for UI | — | Adapters tested against recorded vendor responses once we have sandbox access. [A] |

## 3. Cloud and hosting ❓

| Option | Primary / DR | Notes |
| --- | --- | --- |
| **A. AWS (recommended)** | ap-south-1 Mumbai / ap-south-2 Hyderabad | Two Indian regions, CloudHSM in both [K], MeitY-empanelled [K]. |
| B. Azure | Central India (Pune) / South India (Chennai) | Equivalent; Managed HSM availability per region to verify. [K] |
| C. Indian CSP (ESDS, Yotta, CtrlS, Sify) | Their two DCs | Some co-op banks already use these; often cheaper, weaker managed services. [K] |
| D. Bank-hosted / on-prem | Bank DC + DR site | For large UCBs/StCBs that insist; same Helm charts, bank supplies HSM. [A] |

Recommendation: build for A, keep D possible from day one by avoiding proprietary services in the app layer (only KMS/HSM and object storage sit behind interfaces).

## 4. What I deliberately left out

- No microservices, Kafka, service mesh or multi-cloud in v1. They add audit surface without solving a v1 problem. [A]
- No LLM/AI features touching credit data in v1. Model use on bureau data raises CICRA purpose-limitation and DPDP questions we should answer first. [A]
- No credit scoring/decision engine that decides on its own. Rules produce recommendations; a bank user decides (RBI bars outsourcing the sanction decision [V: research doc]).
