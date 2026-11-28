# 03 · Deployment plan (regulated environment)

Status: **PROPOSED.** Written for option A (AWS Mumbai primary, Hyderabad DR) on EKS. The Azure or on-prem variant maps 1:1 (noted where it differs). Tags: [V] checked this session, [K] background knowledge, [A] my design choice, [VENDOR] needs vendor access.

## 1. Environments and accounts

| Env | Purpose | Data | Account |
| --- | --- | --- | --- |
| `dev` | Engineers, sandbox adapters only | Synthetic only | `cv-dev` |
| `uat` | Bank UAT, vendor UAT endpoints | Synthetic + bank-provided test data, never real customers | `cv-uat` |
| `prod` | Live | Real | `cv-prod` (Mumbai) |
| `dr` | Warm standby | Replica of prod | `cv-dr` (Hyderabad) |
| shared | Log archive, security tooling, CI artifacts | Logs only | `cv-security`, `cv-logarchive` |

- AWS Organizations with SCPs that **deny any region except ap-south-1 and ap-south-2** (and the global services that cannot be avoided, e.g. IAM). [A; enforces localisation by policy, not by habit]
- No human IAM users. SSO via IAM Identity Center with MFA; prod access via short-lived, ticket-linked elevation only. [A]
- Production data never copied to dev/uat. Test data generated. [A]

## 2. Network

```mermaid
flowchart TB
  internet((Internet)) --> waf[WAF + Shield<br/>geo-allow India by default, per-bank IP allow-list optional]
  waf --> alb[ALB, TLS 1.2+]
  subgraph VPC["Prod VPC, 3 AZs, ap-south-1"]
    alb --> ingress[Ingress pods<br/>private subnets]
    ingress --> api[api / worker pods]
    api --> rds[(Postgres Multi-AZ<br/>isolated subnets)]
    api --> redis[(Redis)]
    api --> kc[Keycloak]
    api --> egress[Egress proxy<br/>allow-listed vendor FQDNs]
    egress --> nat[NAT GW, fixed Elastic IPs]
    api -.VPC endpoints.-> s3[(S3)]
    api -.VPC endpoints.-> kms[KMS]
    api --> hsm[CloudHSM]
  end
  nat --> vendors[Bureaus · KYC · AA · AUA/ASA · SMS]
  bankvpn[Bank site-to-site VPN / leased line<br/>optional] --> alb
```

- Subnets: public (ALB, NAT only), private-app (pods), isolated-data (RDS, Redis, HSM, no route to internet). [A]
- Egress: only via proxy with FQDN allow-list; fixed NAT EIPs given to each bureau for whitelisting. [K: bureaus whitelist source IPs] [VENDOR]
- Kubernetes NetworkPolicies default-deny; only declared flows allowed. [A]
- Some banks will want private connectivity (IPSec VPN or MPLS). Supported per tenant on the same ALB with source restriction. [A]
- DNS: Route 53 private zones; public zone with DNSSEC. [A]
- Time: chrony on nodes synced to NIC/NPL NTP servers (CERT-In time-sync direction). [V: requirement exists; exact servers to confirm]

## 3. Kubernetes baseline

- EKS, private API endpoint, managed node groups on Bottlerocket (or AL2023), IMDSv2 only, nodes in private subnets. [A]
- Pod security: restricted profile, non-root, read-only root FS, no privilege escalation, seccomp default. Kyverno policies block unsigned images (cosign verify), `:latest` tags and missing resource limits. [A]
- Secrets: External Secrets Operator pulls from Secrets Manager; no secrets in Git or Helm values. [A]
- Workload identity: IRSA/Pod Identity, one IAM role per workload, least privilege (e.g. only `worker` can call `kms:Decrypt` on tenant keys, only `checks-aadhaar` SA can reach HSM). [A]
- Autoscaling: HPA on CPU + queue depth; PDBs; topology spread across 3 AZs. [A]

## 4. Data stores

| Store | Config |
| --- | --- |
| Postgres (RDS / Aurora PostgreSQL) | Multi-AZ, KMS encryption, TLS enforced (`rds.force_ssl`), IAM auth for humans, PITR 35 days, cross-region automated backups + read replica in Hyderabad, pgaudit for DDL and role changes |
| Redis (ElastiCache) | TLS, AUTH, encryption at rest, no persistence of PII |
| S3 | Block public access at org level, SSE-KMS per tenant key, versioning, Object Lock compliance mode on `audit-anchors` and `reports-raw`, CRR to Hyderabad, VPC-endpoint-only bucket policies |
| CloudHSM | 2 HSMs across AZs in Mumbai, 1+ in Hyderabad, quorum (M of N) for admin ops, keys never exportable in plaintext |

## 5. Key management

| Key | Where | Rotation | Who can use |
| --- | --- | --- | --- |
| Tenant CMK (one per bank) | KMS | Annual automatic | `api`, `worker` roles via grant scoped by encryption context `tenant_id` |
| Tenant DEKs | Wrapped by CMK, stored in DB | Annual re-key, lazy re-encrypt | in-process only |
| Aadhaar vault key | HSM | Per UIDAI guidance [V: HSM mandatory] | `checks-aadhaar` only |
| Audit anchor signing key | HSM | 2 years | `audit` job only |
| Report PDF signing key | HSM (or KMS asymmetric) | 2 years | `documents` |
| AA FIU encryption keys (X25519) | Per tenant, generated in HSM/KMS where supported | Per AA spec | `checks-aa` [K: ReBIT uses ECDH] |
| Bureau client certificates (mTLS, if required) | Vault module, private key encrypted with tenant DEK or imported to HSM | On bureau expiry, with 30/15/7-day alerts | adapter only [VENDOR] |

Key ceremonies (HSM init, quorum setup) are documented, witnessed and recorded in the audit pack. [A]

## 6. CI/CD and change management

```mermaid
flowchart LR
  pr[PR] --> ci[CI: build · unit · Testcontainers · ArchUnit · Semgrep/CodeQL · OSV · Trivy · secret scan · PII-log test]
  ci --> review[2 approvals, CODEOWNERS for security-sensitive paths]
  review --> main[merge to main]
  main --> img[Build image · SBOM · cosign sign · push to ECR (Mumbai)]
  img --> dev[Argo CD → dev auto]
  dev --> uat[Promote to UAT: ZAP DAST · Playwright E2E · cross-tenant suite]
  uat --> cab[Change approval: ticket, risk, rollback plan, bank notice if user-visible]
  cab --> prod[Prod: canary 10% → 100%, auto-rollback on SLO burn]
```

- Branch protection on `main`: signed commits, required checks, no force-push. [A]
- GitHub Actions authenticates to AWS by OIDC; no static keys. Runners: GitHub-hosted for build (code only, no data), self-hosted in-region runners for anything touching UAT/prod. [A]
- Database migrations are backward compatible (expand → migrate → contract) so rollback never needs a down-migration. [A]
- Release notes and change log retained for audit; banks get 7 days' notice of user-visible changes (contractual, to agree). [A]

## 7. Security testing and assurance

| Activity | Frequency | Who |
| --- | --- | --- |
| SAST / SCA / secrets / IaC scanning | Every PR | CI |
| DAST (ZAP baseline + authenticated) | Every UAT deploy | CI |
| External VAPT (web, API, mobile, infra, cloud config) | Before go-live, then every 6 months and after major change | **CERT-In empanelled auditor** [K: banks routinely require this] |
| Cloud security posture (CIS benchmark) | Continuous | Security Hub / Config |
| IS audit of the platform (banks' right to audit) | Annually per bank or pooled | Bank auditors / third party [V: outsourcing directions give audit rights] |
| ISO/IEC 27001:2022 certification | Target within 12 months of launch | Certification body [A, banks will ask] |
| SOC 2 Type II | Optional, later | [A] |
| Red team / tabletop incident drill | Annually | Third party + internal |

## 8. Monitoring, SOC and incident response

- Logs: app (JSON, PII-masked), audit (separate store), infra (CloudTrail, VPC Flow Logs, EKS audit, WAF). Retained **≥ 180 days in India** [V: CERT-In], archived 1 year+ in `cv-logarchive` with Object Lock. [A]
- Detection: GuardDuty, Security Hub, Wazuh rules for auth anomalies, mass PII reads, off-hours exports, cross-tenant access attempts. [A]
- Per-bank security event feed (syslog/CEF or webhook) so the bank's SOC sees events for its tenant. [A]
- Incident timelines to build runbooks around:
  - CERT-In: report within **6 hours** of noticing a specified incident. [V]
  - RBI: the bank reports to RBI; contract will require us to notify the bank immediately (target ≤ 2 hours). [K; RBI expects banks to report cyber incidents to RBI within a short window, exact hours to confirm in each bank's framework]
  - DPDP: the bank (Data Fiduciary) intimates the Data Protection Board without delay and a detailed report within **72 hours**; our contract duty is to inform the bank fast enough for that. [V: secondary sources on DPDP Rules 2025]
- On-call rota, severity matrix, comms templates for banks, post-incident review within 5 working days. [A]

## 9. Backup, DR and BCP

| Item | Plan |
| --- | --- |
| RPO 15 min | Aurora cross-region replica (seconds lag) or RDS cross-region automated backups + WAL; S3 CRR |
| RTO 4 h | Hyderabad has EKS cluster pre-provisioned at minimal size, images replicated, Terraform state ready; DNS failover runbook |
| Keys in DR | KMS multi-region keys (replica in ap-south-2); CloudHSM cluster in Hyderabad restored from backup with quorum |
| Backups | Daily snapshots retained 35 days, monthly retained 1 year, all encrypted, copy in DR region, restore tested monthly |
| DR drill | Full failover drill twice a year, report shared with banks [A; banks' BCP policies will ask for evidence] |
| Vendor outage | Per-bureau circuit breaker; case shows "bureau unavailable", officer can retry or switch bureau if bank policy allows |
| People/BCP | Documented runbooks, at least two people able to perform every critical procedure, HSM quorum holders split across locations |

## 10. Go-live checklist (per bank)

1. Outsourcing due-diligence pack sent to bank: architecture, data flow, control matrix, VAPT report, ISO status, DR results, sub-processor list (cloud, SMS, KYC, AA TSP). [V: outsourcing directions require due diligence and sub-contractor approval]
2. Master service agreement + DPA signed with RBI-mandated clauses: audit/inspection rights for bank and RBI, data localisation, confidentiality, BCP, exit/termination assistance, sub-contracting approval, breach notification. [V: directions]
3. Bank provides: bureau membership IDs + credentials per bureau, consent text, product check-plans, user list, IP ranges, SSO metadata (if any), branding. [VENDOR]
4. Bureau confirms provider model and whitelists our NAT IPs; UAT pull succeeds. [VENDOR]
5. UAT sign-off by bank (maker-checker on decision, audit export verified by bank auditor).
6. Tenant created via platform console with maker-checker; CMK created; Keycloak realm configured; MFA enforced.
7. Production smoke test with bank-approved test borrower (consented).
8. Hypercare 2 weeks.

## 11. Exit plan

On termination: full export (JSON + PDFs + audit chain with verification tool) to the bank within an agreed window, then crypto-shred tenant keys and certify deletion. [V: outsourcing directions require exit strategy; mechanics are A]

## 12. Cost sketch (very rough, unverified) [A]

Prod + DR baseline on AWS Mumbai for v1 scale is roughly in the range of USD 4–8k/month, dominated by CloudHSM (2–3 HSMs), Multi-AZ Postgres and EKS nodes. CloudHSM alone is a large share; skipping Aadhaar storage in v1 (architecture §7) lets us defer HSM to the signing key only or use KMS asymmetric keys instead. Get a real quote before relying on this.
