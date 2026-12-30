# Credit Verification Platform for Co-operative Banks

Working name: *Sahakar Verify* (placeholder). A multi-tenant verification platform for Indian urban, state and district co-operative banks: CRM → consented KYC → credit bureau pulls under each bank's own membership → Account Aggregator income checks → field visits → maker-checker credit decision, with an inspection-ready audit trail.

**Status:** backend foundation built (Java 21 + Spring Boot). All vendor adapters are synthetic stand-ins until credentials arrive. Decisions: [docs/adr/](docs/adr/README.md).

## Repository layout (planned)

```
apps/web/              Bank staff app (IBM Carbon Web Components)
apps/field-agent/      Android field agent app (phase 2)
services/api/          Spring Boot modular monolith (core modules)
services/api/adapters/ Bureau, KYC, Aadhaar, AA, SMS adapters + sandbox twins
infra/terraform/       Cloud infrastructure (India regions only)
infra/helm/            Kubernetes charts
ops/runbooks/          Incident, DR, key ceremony, onboarding runbooks
docs/                  Research, prototype, architecture, compliance, ADRs
```

Built so far: `services/api/` (see its [README](services/api/README.md)), `apps/web/` (see its [README](apps/web/README.md)), `deploy/local/` (docker-compose), `.github/workflows/api-ci.yml`. Other folders come later.

## Real integrations

Bureau, Aadhaar, AA and KYC adapters need vendor contracts, credentials and sandbox access that we do not have yet. Until then, deterministic sandbox adapters stand in. See [docs/integrations/adapters.md](docs/integrations/adapters.md).
