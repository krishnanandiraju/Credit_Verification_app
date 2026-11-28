-- Test-only: mirrors what infra creates in real environments.
CREATE ROLE cvp_app NOLOGIN NOBYPASSRLS;
CREATE ROLE cvp_app_login LOGIN PASSWORD 'app_test_pw' NOBYPASSRLS IN ROLE cvp_app;
