# ADR-0004: Pooled tenancy with Postgres RLS + per-tenant keys

Status: **Accepted as built** (2026-11-28)

- Every tenant table has `tenant_id`, `ENABLE` + `FORCE ROW LEVEL SECURITY`, policy `tenant_id = cvp_current_tenant()`.
- App connects as a login in role `cvp_app` (`NOBYPASSRLS`, not owner, column-level grants). Flyway runs as the owner.
- `TenantBindingDataSource` sets `app.tenant_id` on every connection checkout from the verified JWT's `tenant_id` claim. No tenant bound = zero rows.
- PII fields are AES-256-GCM encrypted with a per-tenant DEK, AAD = tenant + field, so a leaked row is useless to another tenant even if RLS failed.
- Tested in `DatabaseSecurityIT` with raw SQL as the app role.
