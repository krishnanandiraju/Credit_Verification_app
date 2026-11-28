# ADR-0006: Self-hosted Keycloak, realm per bank, MFA mandatory

Status: **Accepted for local; production setup pending** (2026-11-28)

- One realm per bank. The API trusts only listed realms (`cvp.security.realms`), requires audience `cvp-api`, and pins each tenant to its realm issuer (`tenant.oidc_issuer`) so a realm admin cannot mint tokens for another bank.
- MFA: `CONFIGURE_TOTP` is a default required action, so no user gets a token before enrolling TOTP (verified locally: password grant returns "Account is not fully set up"). Password grant disabled on the web client; PKCE S256.
- Password policy length 12 + complexity + history 5 + 90-day expiry; brute-force lockout after 5 failures; session idle 15 min, max 8 h; access token 5 min. [A] defaults, confirm with banks' IT policies.
- Local realm: `deploy/local/keycloak/realm-sucb.json`. Production (HA, own Postgres, TLS, WebAuthn, admin console off the public network) still to do.
