import { expect, type Page, test } from "@playwright/test";
import { expectAccessible, openAs } from "./helpers";

/** Follows the demo guide exactly as a presenter would, one application per loan type. */
const dialog = (page: Page) => page.locator("cvp-reason-modal cds-modal");
const status = (page: Page) => page.locator("main .head").first();
async function start(page: Page, title: RegExp) {
  await openAs(page, "officer1", "#/queue");
  const guide = page.getByRole("combobox", { name: "Walk through a loan" });
  await guide.selectOption((await guide.locator("option", { hasText: title }).getAttribute("value"))!);
  await expect(page.locator(".guide h2")).toContainText("Step 1 of");
}
async function next(page: Page, who: string) {
  await page.getByRole("button", { name: "Next step" }).click();
  await expect(page.locator(".guide h2")).toContainText(who);
  await expect(page.locator(".who")).toContainText(who);
}
async function press(page: Page, button: string, confirm: string, reason: string) {
  await page.locator("main").getByRole("button", { name: button, exact: true }).click();
  await dialog(page).getByRole("textbox", { name: "Reason (required)" }).fill(reason);
  await dialog(page).getByRole("button", { name: confirm, exact: true }).click();
  await expect(dialog(page)).not.toHaveAttribute("open");
}
const openCheck = (page: Page, name: string) => page.locator(".doc-list button", { hasText: name }).click();
async function verifyChain(page: Page) {
  await page.getByRole("button", { name: "Verify audit chain" }).click();
  await expect(page.getByText("Audit chain is intact.")).toBeVisible();
}

test("personal loan goes from no consent to approved", async ({ page }) => {
  await start(page, /Personal/);
  await page.getByRole("button", { name: "Run PAN check" }).click();
  await expect(page.locator("cds-inline-notification").first()).toContainText("No valid consent");
  await next(page, "Loan officer");
  await page.getByRole("button", { name: "Record signed consent" }).click();
  await page.getByRole("button", { name: "Run PAN check" }).click();
  await page.getByRole("button", { name: "Run Credit bureau" }).click();
  await page.getByRole("button", { name: "Pull report" }).click();
  await expect(page.getByRole("button", { name: /View result/ })).toHaveCount(3);
  await next(page, "Verifier");
  for (let i = 0; i < 4; i++) {
    await press(page, "Positive", "Confirm", "Report matches the application");
    await expect(page.locator(".doc-list cds-tag", { hasText: "Positive" })).toHaveCount(i + 1);
  }
  await expect(status(page)).toContainText("Ready for decision");
  await next(page, "Loan officer");
  await press(page, "Approve", "Submit decision", "Income and all reports support the loan");
  await next(page, "Sanction authority");
  await press(page, "Approve", "Approve", "Within my sanction limit");
  await expect(status(page)).toContainText("Decided");
  await next(page, "Auditor");
  await expect(page.locator("cds-table-row", { hasText: "Consent recorded" })).toHaveCount(1);
  await expect(page.locator("cds-table-row", { hasText: "Within my sanction limit" })).toContainText("sanction1");
  await verifyChain(page);
});

test("business loan is rejected on the promoter background check", async ({ page }) => {
  await start(page, /Business/);
  await openCheck(page, "Promoter background");
  await expect(page.locator("main")).toContainText("2 open cheque-bounce cases");
  await press(page, "Negative", "Confirm", "Two open court cases were not declared");
  await next(page, "Verifier");
  await openCheck(page, "Turnover");
  await press(page, "Refer", "Confirm", "GST sales are below declared sales");
  await next(page, "Loan officer");
  await expect(page.getByRole("region", { name: "Decision" })).toContainText("Promoter background negative");
  await press(page, "Reject", "Submit decision", "Undeclared court cases and low sales");
  await next(page, "Sanction authority");
  await press(page, "Approve", "Approve", "I agree with the rejection");
  await expect(status(page)).toContainText("Decided");
});

test("housing loan is referred because of the title problem", async ({ page }) => {
  await start(page, /Housing/);
  await openCheck(page, "Legal title search");
  await expect(page.locator("main")).toContainText("Seller's 2017 mortgage not released");
  await next(page, "Loan officer");
  await page.locator("main").getByRole("button", { name: "Approve", exact: true }).click();
  await expect(dialog(page)).toContainText("override the recommendation?");
  await dialog(page).getByRole("button", { name: "Cancel" }).click();
  await next(page, "Loan officer");
  await press(page, "Refer", "Submit decision", "Wait for the mortgage release");
  await next(page, "Sanction authority");
  await expect(page.getByText("Officer's reason: Wait for the mortgage release")).toBeVisible();
  await press(page, "Approve", "Approve", "Agreed, hold until released");
  await expect(status(page)).toContainText("Decided");
});

test("vehicle loan override is stopped by the approver", async ({ page }) => {
  await start(page, /Vehicle/);
  await expect(page.getByRole("region", { name: "Decision" })).toContainText("Override: Policy exception");
  await next(page, "Sanction authority");
  await openCheck(page, "Used vehicle valuation");
  await expect(page.locator("main")).toContainText("₹5,10,000");
  await next(page, "Sanction authority");
  await press(page, "Reject", "Reject", "The loan is more than the car is worth");
  await expect(status(page)).toContainText("Ready for decision");
  await next(page, "Auditor");
  await expect(page.locator("cds-table-row", { hasText: "The loan is more than the car is worth" })).toContainText("sanction1");
  await expect(page.locator("cds-table-row", { hasText: "Existing member with a good repayment record" })).toContainText("officer1");
});

test("education loan is reviewed by an auditor who can change nothing", async ({ page }) => {
  await start(page, /Education/);
  for (const check of ["Institution and course", "Admission, fees", "Co-applicant"]) {
    await openCheck(page, check);
    await expect(page.locator("main")).toContainText("points match the application");
  }
  await expect(page.getByRole("button", { name: "Negative", exact: true })).toHaveCount(0);
  await next(page, "Auditor");
  await expect(page.getByRole("button", { name: /Reveal/ })).toHaveCount(0);
  await expectAccessible(page);
  await next(page, "Auditor");
  await expect(page.locator("cds-table-row", { hasText: "Existing" })).toHaveCount(0);
  await verifyChain(page);
});

test("the queue opens with the five loan types on top, and starting over restores them", async ({ page }) => {
  await start(page, /Vehicle/);
  await page.getByRole("button", { name: "Start over" }).click();
  await expect(page.locator("main h1")).toHaveText("Application queue");
  const top = (await page.locator("cds-table-row").allInnerTexts()).slice(0, 5).join("\n");
  for (const p of ["Personal", "Business", "Home", "Vehicle", "Education"]) expect(top).toContain(`${p} loan`);
});

test("the verifier's list opens a waiting report", async ({ page }) => {
  await openAs(page, "verifier1", "#/verifications");
  await page.locator("cds-table-row", { hasText: "LN-2026-1102" }).filter({ hasText: "Turnover" }).getByRole("link").click();
  await expect(page.locator(".doc-list [aria-current=true]")).toContainText("Turnover");
  await expect(page.locator("main")).toContainText("9 of 12 months");
});
