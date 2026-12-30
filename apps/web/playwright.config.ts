import { defineConfig } from "@playwright/test";

// Runs against the in-browser sample data; no API, database or Keycloak needed.
export default defineConfig({
  testDir: "tests/ui",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0,
  reporter: [["list"]],
  use: { baseURL: "http://localhost:5173", viewport: { width: 1366, height: 850 }, trace: "retain-on-failure" },
  webServer: { command: "npm run demo", url: "http://localhost:5173", reuseExistingServer: !process.env.CI },
});
