# ADR-0008: Provider credentials encrypted in the database

Status: **Proposed** (2026-12-27).

Banks need to enter their own provider credentials, but the cloud, and so the secret store, is not chosen (ADR-0002).

Decision: `EncryptedCredentialVault` stores them in `provider_credential`, encrypted in the app with the bank's own data key (AES-256-GCM, bound to bank and provider). The database holds ciphertext and a keyed fingerprint only.

- Values are write-only: no API returns them.
- A version that is replaced or disconnected is wiped. The record of who saved it stays. Database backups may keep the old ciphertext until they expire.
- The `prod` profile still refuses to start without a KMS key provider, so no live bank can use this with development keys.
- This replaces the earlier rule that no secret, even encrypted, is in this database. A secret store can still replace the class behind `CredentialVault`.
