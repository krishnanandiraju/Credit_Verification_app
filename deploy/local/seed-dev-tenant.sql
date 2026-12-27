-- Local only: register the sample bank and the own-report (consumer) tenant after the API has run its migrations.
-- docker compose -f deploy/local/docker-compose.yml exec -T postgres psql -U cvp_owner -d cvp < deploy/local/seed-dev-tenant.sql
INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer)
VALUES ('11111111-1111-4111-8111-111111111111', 'SUCB', 'Sample Urban Co-op Bank (synthetic)', 'UCB', 'SANDBOX',
        'http://localhost:8081/realms/sucb')
ON CONFLICT (id) DO NOTHING;

INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer)
VALUES ('22222222-2222-4222-8222-222222222222', 'SELF', 'Own-report service (synthetic)', 'CONSUMER', 'SANDBOX',
        'http://localhost:8081/realms/consumer')
ON CONFLICT (id) DO NOTHING;

-- Local shortcut: switches the sandbox report provider on without the two-admin approval.
-- RLS applies to the owner too, so bind the tenant first.
SELECT set_config('app.tenant_id', '22222222-2222-4222-8222-222222222222', false);
INSERT INTO provider_config (tenant_id, provider, environment, enabled, updated_by)
VALUES ('22222222-2222-4222-8222-222222222222', 'CONSUMER_BUREAU_SANDBOX', 'SANDBOX', true, 'local-seed')
ON CONFLICT (tenant_id, provider) DO NOTHING;
