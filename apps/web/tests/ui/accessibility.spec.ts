import { expect, test } from "@playwright/test";
import { caseId, expectAccessible, openAs } from "./helpers";

const SCREENS: [string, string, string][] = [
  ["queue", "sanction1", "#/queue"],
  ["profile", "officer1", `#/cases/${caseId(0)}/profile`],
  ["documents", "officer1", `#/cases/${caseId(0)}/documents`],
  ["credit checks", "officer1", `#/cases/${caseId(0)}/checks`],
  ["field and desk checks", "verifier1", `#/cases/${caseId(101)}/verifications`],
  ["worklist", "verifier1", "#/verifications"],
  ["approvals", "sanction1", "#/approvals"],
  ["audit trail", "auditor1", "#/audit"],
];
for (const theme of ["g10", "g100"]) {
  for (const [name, user, hash] of SCREENS) {
    test(`${name} has no WCAG 2.1 AA violations in ${theme}`, async ({ page }) => {
      await page.addInitScript((t) => localStorage.setItem("theme", t), theme);
      await openAs(page, user, hash);
      await expect(page.locator("cds-inline-loading")).toHaveCount(0);
      await expect(page.locator("html")).toHaveAttribute("data-theme", theme);
      await expectAccessible(page);
    });
  }
}
