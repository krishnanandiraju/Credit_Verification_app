# ADR-0002: Cloud hosting

Status: **On hold** (2026-11-28). Recommendation was AWS Mumbai + Hyderabad DR.

Consequence for code until decided: the app stays cloud-agnostic. Only three seams touch the cloud, all behind interfaces:
`TenantKeyProvider` (KMS/HSM), `CredentialVault` (secret store), object storage (not built yet). Dev implementations exist; the `prod` profile refuses to start with the dev key provider.
