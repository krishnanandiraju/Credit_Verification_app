# Credit Verification Platform for Co-operative Banks

Working name: *Sahakar Verify* (placeholder). A multi-tenant verification platform for Indian urban, state and district co-operative banks: CRM → consented KYC → credit bureau pulls under each bank's own membership → Account Aggregator income checks → field visits → maker-checker credit decision, with an inspection-ready audit trail.

**Status:** design phase. Stack and architecture are proposed and awaiting confirmation; see [docs/](docs/README.md).

## Repository layout (planned)

```
apps/web/              React + TypeScript bank-staff app
apps/field-agent/      Android field agent app (phase 2)
services/api/          Spring Boot modular monolith (core modules)
services/api/adapters/ Bureau, KYC, Aadhaar, AA, SMS adapters + sandbox twins
infra/terraform/       Cloud infrastructure (India regions only)
infra/helm/            Kubernetes charts
ops/runbooks/          Incident, DR, key ceremony, onboarding runbooks
docs/                  Research, prototype, architecture, compliance, ADRs
```

Only `docs/` exists today. Code folders are created once the stack is confirmed.

## Real integrations

Bureau, Aadhaar, AA and KYC adapters need vendor contracts, credentials and sandbox access that we do not have yet. Until then, deterministic sandbox adapters stand in. See [docs/integrations/adapters.md](docs/integrations/adapters.md).
