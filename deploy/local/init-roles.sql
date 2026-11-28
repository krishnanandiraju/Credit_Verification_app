-- Local only. In real environments these roles come from infra with secrets from the secret store.
CREATE ROLE cvp_app NOLOGIN NOBYPASSRLS;
CREATE ROLE cvp_app_login LOGIN PASSWORD 'local_app_pw' NOBYPASSRLS IN ROLE cvp_app;
