-- Local only: register the sample bank after the API has run its migrations.
-- docker compose -f deploy/local/docker-compose.yml exec -T postgres psql -U cvp_owner -d cvp < deploy/local/seed-dev-tenant.sql
INSERT INTO tenant (id, code, name, bank_type, environment, oidc_issuer)
VALUES ('11111111-1111-4111-8111-111111111111', 'SUCB', 'Sample Urban Co-op Bank (synthetic)', 'UCB', 'SANDBOX',
        'http://localhost:8081/realms/sucb')
ON CONFLICT (id) DO NOTHING;
