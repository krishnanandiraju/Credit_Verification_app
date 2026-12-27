# Integration adapters

Status: **PROPOSED contracts.** No vendor has been contacted and no credential, sandbox or spec has been received. Everything marked **[VENDOR]** is blocked until we have that vendor's onboarding kit. Request/response fields shown are our normalised model, not any vendor's wire format.

## 1. Common contract (Java, `platform-core`)

```java
public interface ExternalCheckAdapter<REQ, RES> {
  ProviderId provider();                       // e.g. BUREAU_CIBIL
  Set<Environment> supportedEnvironments();    // SANDBOX, UAT, PRODUCTION
  CredentialSchema credentialSchema();         // drives the S13 credentials form per provider
  ConnectionTestResult testConnection(TenantContext t, ResolvedCredentials c);
  AdapterResult<RES> execute(TenantContext t, ResolvedCredentials c, REQ request, IdempotencyKey key);
}

public sealed interface AdapterResult<T> {
  record Success<T>(T normalised, RawPayload raw, VendorRef ref) implements AdapterResult<T> {}
  record Pending<T>(VendorRef ref, Duration pollAfter) implements AdapterResult<T> {}   // async vendors (AA)
  record Failure<T>(ErrorClass cls, String vendorCode, String safeMessage, RawPayload raw) implements AdapterResult<T> {}
}
enum ErrorClass { RETRYABLE, AUTH, INVALID_INPUT, NO_RECORD, CONSENT, VENDOR_DOWN, FINAL }
```

- `CredentialSchema` lists the fields a bank admin must enter (labels, secret or not, file upload for certs). Each adapter declares its own; the UI renders from it. This replaces the prototype's generic placeholder fields. [A]
- `ResolvedCredentials` is created by `vault` just before the call and zeroed after. [A]
- `RawPayload` is encrypted and stored by the executor, not the adapter. [A]

## 2. Ports

| Port | Normalised request | Normalised result | First adapters |
| --- | --- | --- | --- |
| `BureauAdapter` | applicant identity (name, DOB, gender, PAN, mobile, addresses), purpose code, loan type/amount, enquiry type (hard/soft if supported) | score + version, accounts (lender type, product, sanctioned, balance, overdue, DPD 36-month grid), enquiries, addresses/IDs on file, alerts (suit filed, wilful default, written-off) | CIBIL, Experian, Equifax, CRIF High Mark |
| `KycProvider` | doc type + number (+ name/DOB for match) | valid/invalid, name match score, status (e.g. PAN operative/inoperative, Aadhaar-PAN linked flag where returned) | one licensed aggregator for PAN, DL, Voter ID, Passport, GSTIN |
| `AadhaarProvider` | consent ref, auth type (OTP / offline XML / face), reference key | auth result, eKYC demographic data (if KUA), response code, masked number | bank's own AUA/KUA, StCB's AUA/KUA for DCCBs, or an ASA |
| `AccountAggregatorFiu` | consent request (FI types, date range, frequency, purpose code), applicant VUA/mobile | consent handle → status webhook → encrypted FI data → decrypted statements | an FIU TSP integration, or direct ReBIT FIU module |
| `StatementAnalyser` | decrypted statements | income estimate, bounces, EMI obligations, FOIR inputs | in-house rules v1 [A] |
| `SmsGateway` | DLT template id, variables, mobile | message id, delivery status | DLT-registered provider |
| `FieldVisitProvider` (phase 2) | visit type, address, geo-fence, due by | outcome, photos, geo-tags, agent id, timestamps | own app; partner agencies via API later |

## 3. Per-vendor status and what we need

| Adapter | What we need before real code can be verified | Known/likely auth | Status |
| --- | --- | --- | --- |
| Bureau: TransUnion CIBIL | Member onboarding kit from the bank's CIBIL relationship manager; confirmation that a TSP can call on the member's behalf; UAT credentials; IP whitelisting | Likely member ID + user/password + possibly certificate; XML or JSON over HTTPS [K, unverified] | **[VENDOR] blocked** |
| Bureau: Experian | Same | [K, unverified] | **[VENDOR] blocked** |
| Bureau: Equifax | Same | [K, unverified] | **[VENDOR] blocked** |
| Bureau: CRIF High Mark | Same | [K, unverified] | **[VENDOR] blocked** |
| KYC aggregator | Pick a vendor; sign contract; sandbox API key | API key / OAuth client credentials [K] | **[VENDOR] vendor not chosen** (PAN is now direct, next row) |
| PAN direct (Protean/NSDL) | Entity registration with Protean; usually only for eligible entities | Signed requests with a registered certificate [K] | **Built from the public V1.2 document, not yet run against Protean.** See `provider-onboarding.md` |
| Aadhaar auth/eKYC | Bank's or StCB's AUA/KUA licence + ASA, or a licensed sub-AUA route; UIDAI pre-production access | Signed Auth XML (HSM), licence keys [K] | **[VENDOR] blocked; depends on bank** |
| Account Aggregator | Bank registered as FIU with an AA (via Sahamati onboarding); FIU TSP contract or direct certification | JWS-signed requests, ECDH key exchange for FI data [K] | **Built for Setu from its public docs, not yet run against Setu.** See `provider-onboarding.md` |
| SMS | DLT entity + headers + templates per bank | API key [K] | **[VENDOR]** |

## 4. Sandbox twins (buildable now)

For every port we build `*-sandbox` adapters returning deterministic fixtures keyed on input (e.g. PAN ending `0000F` = no record, `1111F` = thin file, `9999F` = vendor timeout). This lets the full product, tests and bank demos run end to end before any vendor signs. Fixtures are labelled as synthetic in the UI and can never be enabled for a production tenant. [A]

## 5. Rules for every real adapter

1. Credentials only from `vault`, per tenant and environment. No platform-level credentials for bureaus. [A]
2. One enquiry per idempotency key; never auto-retry a bureau pull that may have reached the bureau. [A]
3. Record vendor request id, latency, response code; raw payload stored encrypted, hash in audit. [A]
4. Contract tests (Pact/WireMock) recorded from UAT once available; a nightly UAT smoke test per tenant config. [A]
5. Vendor spec version pinned in the adapter and shown on S12. [A]
