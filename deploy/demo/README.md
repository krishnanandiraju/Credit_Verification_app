# Demo on your own computer

Made-up data only. No bureau, bank or government service is contacted. This branch combines pull requests 5, 6 and 7 for the demo and is not meant to be merged.

1. Install [Docker Desktop](https://www.docker.com/products/docker-desktop/), start it, and wait until it says it is running.
2. Double-click `start-demo.cmd` in this folder. (macOS or Linux: run `./start-demo.sh`.) The first start downloads and builds the app.
3. Your browser opens <http://localhost:8090>. Click through the eight steps, then pick another applicant in step 2.
4. Double-click `stop-demo.cmd` when you are done. It deletes the demo data.

Ports 5432, 8080, 8081, 8090 and 9090 must be free.

## The two real screens

The password for every demo account is `Local-Dev-Only-1!`.

| Screen | Sign in as | Try |
| --- | --- | --- |
| [Provider setup](http://localhost:8080/setup/?bank=SUCB) | `admin1`, then `admin2` to approve | Protean: user ID `DEMOBANK`, and the two files in `deploy/local/demo/`. Setu: `demo-client`, `demo-secret`, `demo-product` |
| [Borrower's own report](http://localhost:8080/my-report/) | `borrower1` | PAN `ABCPS3456F`, any mobile, OTP `123456` |

## What is not real

- The loan case page is for demos only. Bank staff have no screens for loan cases yet; the page calls the same API those screens would use.
- Every check result is practice data. The Protean and Setu connections go to our simulator.
- Sign-in here skips the authenticator app that the real setup requires, and the demo page signs in as every member of staff.
- The approve, refer and reject limits are placeholders, not any bank's policy.
