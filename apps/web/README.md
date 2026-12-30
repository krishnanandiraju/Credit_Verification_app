# cvp-web

Bank staff screens, built with IBM Carbon Web Components (`@carbon/web-components`), Lit, TypeScript and Vite. Why: [ADR-0010](../../docs/adr/0010-carbon-web-components.md). Screens, endpoints and gaps: [carbon-screens.md](../../docs/ui/carbon-screens.md).

```bash
npm ci
npm run demo       # sample data in the browser, no server needed: http://localhost:5173
npm run dev        # live: API on :8080 and Keycloak on :8081, from deploy/local
npm test           # unit tests
npm run test:ui    # Playwright, against sample data (first time: npx playwright install chromium)
npm run build      # type check and production build in dist/
```

- **Sample data** (`src/api/demo.ts`) is loaded only in demo mode and is left out of `npm run build`. CI checks this. A dark bar at the bottom switches the person you are viewing as and starts a walkthrough; it is not part of the product.
- The sample data has one made-up application for each loan type (personal, business, housing, vehicle, education), each at a different stage. "Walk through a loan" opens the right screen as the right person at each step, and "Start over" resets the data.
- **Field and desk checks** (visits, employer, title search, valuation and so on) exist only as screens with sample data. The API has no endpoint for them, and the sample recommendation that uses them is not the real engine's rule.
- **Live** calls `/api/v1` through the Vite proxy. A screen whose endpoint does not exist says which one is missing; it never shows sample data. Tokens are kept in memory only, so a page reload asks to sign in again.
- **Install scripts are off** (`.npmrc`). Carbon and Plex packages run IBM usage telemetry on install; this stops it.
- **Themes**: `g10` by default, `g100` from the header button. The choice is kept in the browser.
- **Licences**: Carbon is Apache-2.0, IBM Plex is OFL-1.1, Lit is BSD-3-Clause. The texts are in `public/licenses/` and are copied into every build. Keep them.

Hosting is not decided yet. Whatever serves `dist/` must send `/api` to the API on the same origin, and set a Content-Security-Policy with the Keycloak origin in `connect-src`.
