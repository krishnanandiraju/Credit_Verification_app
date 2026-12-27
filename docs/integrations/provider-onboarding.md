# Connecting a provider

A bank administrator opens `/setup/?bank=CODE`, signs in and does this for each provider. No code change is needed.

1. Enter the credentials. They are encrypted and never shown again.
2. Press **Test connection**.
3. Press **Connect**. A second administrator approves.

## What works today

| Check | Provider | Status |
| --- | --- | --- |
| PAN | Protean | Built from [document V1.2](https://tinpan.proteantech.in/downloads/online-pan-verification/downloads/PAN%20Verification%20API%20Integration%20document%20V1.2.pdf). Tested only against our simulator |
| Bank statements | Setu Account Aggregator | Built from [Setu's docs](https://docs.setu.co/data/account-aggregator/quickstart). Tested only against our simulator |
| Credit bureau | CIBIL, Experian, Equifax, CRIF High Mark | Waiting for specifications. The screen lists them and takes no credentials |
| Aadhaar, SMS | None chosen | Practice data only |

The simulator follows our reading of the documents. It cannot prove that the real provider agrees.

## What the bank brings

- **Protean:** user ID, signing certificate and private key, both as PEM files. The bank registers with Protean and keeps a prepaid balance.
- **Setu:** client ID, client secret and product instance ID, from the bank's Setu Bridge account.

## To confirm with real test access

**Protean**

- Whether `User_ID`, `Records_count`, `Request_time`, `Transaction_ID` and `Version` are HTTP headers. The document only says "header"; we send HTTP headers.
- The signature algorithm. The document does not name it; we use SHA256withRSA.
- The exact bytes to sign. We sign the `inputData` array exactly as sent.
- The time format. The field table and the samples differ; we follow the table (`2024-06-01T09:58:15`).
- The test address is a bare IP. If its certificate does not match, the connection fails and Protean must give a host name. We do not switch off certificate checks.
- The connection test sends no PAN and treats "no PANs entered" as a pass. Protean may check that before the login, so confirm with one real PAN.
- Many Indian signing certificates are issued on a USB token whose key cannot be exported. If the bank's is, it needs a certificate meant for server signing, or an HSM integration we have not built. [K, unverified]

**Setu**

- The login address. The Account Aggregator pages do not give one. We use `orgservice-prod.setu.co/v1/users/login`, seen in a [public integration](https://github.com/viralala/pathway-credit-recourse/pull/3). Setu's general docs list [`uat.setu.co/api/v2/auth/token`](https://docs.setu.co/dev-tools/bridge/v1/org-settings/api-keys/oauth). Change `cvp.providers.setu.login` if needed.
- The `/v2/sessions` path. The docs show `/sessions` without a base address.
- Where transactions sit in the session answer. If the list is missing we report income as unknown, not zero.
- Setu's notifications have no documented signature, so we ask Setu for the status instead of trusting an inbound call.

Income, bounce and EMI figures are pointers read from narrations. They do not affect the recommendation.

## Run the demo

```bash
./deploy/local/make-demo-cert.sh
docker compose -f deploy/local/docker-compose.yml up --build
docker compose -f deploy/local/docker-compose.yml exec -T postgres psql -U cvp_owner -d cvp < deploy/local/seed-dev-tenant.sql
```

Open `http://localhost:8080/setup/?bank=SUCB` and sign in as `admin1`, then as `admin2` in a private window. The first password is `Local-Dev-Only-1!`; you will be asked to change it and add an authenticator app.

- **PAN:** user ID `DEMOBANK`, and the two files from `deploy/local/demo/`.
- **Bank statements:** `demo-client`, `demo-secret`, `demo-product`.

To open the applicant's consent link in a browser, add `127.0.0.1 provider-simulator` to your hosts file.

Never enter real credentials in the demo. It uses a development key that is in the repository.
