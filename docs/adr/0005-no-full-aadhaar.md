# ADR-0005: v1 does not store full Aadhaar numbers

Status: **Accepted** (2026-11-28)

The number passes once to the bank's (or StCB's) AUA/KUA and is dropped. We keep `aadhaar_last4` and `aadhaar_ref` only (schema enforces 4 digits). `AadhaarRequest` holds the number as `char[]` and redacts `toString()`. Verhoeff checksum is validated before any call.

Revisit if a bank needs us to hold Aadhaar for them: that brings Aadhaar Data Vault + HSM into scope (UIDAI).
