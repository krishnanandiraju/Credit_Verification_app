import { expect, test } from "@playwright/test";
import { caseId, openAs } from "./helpers";

test("identifiers are masked, a permitted role can reveal one, and the reveal is audited", async ({ page }) => {
  await openAs(page, "officer1", `#/cases/${caseId(0)}`);
  const pan = page.locator("cvp-masked[name=PAN]");
  await expect(pan).toContainText("XXXXXX000Q");
  await expect(page.locator("main")).not.toContainText("ZZZPK1000Q");
  await page.getByRole("button", { name: "Reveal PAN" }).click();
  await expect(pan).toContainText("ZZZPK1000Q");
  await page.getByRole("button", { name: "Hide PAN" }).click();
  await expect(pan).toContainText("XXXXXX000Q");
  await page.getByRole("tab", { name: "Audit trail" }).click();
  await expect(page.locator("cds-table-row", { hasText: "Revealed pan" })).toContainText("officer1");
});

test("an auditor cannot reveal identifiers", async ({ page }) => {
  await openAs(page, "auditor1", `#/cases/${caseId(0)}`);
  await expect(page.locator("cvp-masked").first()).toContainText("XXXXXX");
  await expect(page.getByRole("button", { name: /Reveal/ })).toHaveCount(0);
});

test("a verifier uploads a document, compares it and rejects it with a reason", async ({ page }) => {
  await openAs(page, "verifier1", `#/cases/${caseId(2)}/documents`);
  await page.getByRole("combobox", { name: "Document type" }).selectOption("BANK_STATEMENT");
  const png = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
  await page.locator("cds-file-uploader-button input").setInputFiles({ name: "statement.png", mimeType: "image/png", buffer: png });
  await expect(page.locator(".doc-list [aria-current=true]")).toContainText("statement.png");
  await expect(page.getByRole("region", { name: "Application data" })).toContainText("Fatima Shaikh");
  await page.getByRole("button", { name: "Rejected", exact: true }).click();
  const dialog = page.locator("cvp-reason-modal cds-modal");
  await dialog.getByRole("textbox", { name: "Reason (required)" }).fill("Page is not readable");
  await dialog.getByRole("button", { name: "Confirm" }).click();
  await expect(page.locator(".review-bar")).toContainText("Reason: Page is not readable");
  await expect(page.locator(".doc-list [aria-current=true]")).toContainText("Rejected");
});

test("a file of the wrong type is refused with an inline error", async ({ page }) => {
  await openAs(page, "officer1", `#/cases/${caseId(2)}/documents`);
  await page.locator("cds-file-uploader-button input").setInputFiles({ name: "macro.docm", mimeType: "application/msword", buffer: Buffer.from("x") });
  await expect(page.locator("cds-inline-notification")).toContainText("Use a PDF, JPG or PNG file");
});
