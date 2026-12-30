import { expect, type Page, test } from "@playwright/test";
import { caseId, expectAccessible, openAs } from "./helpers";

const dialog = (page: Page) => page.locator("cvp-reason-modal cds-modal");
const reason = (page: Page) => dialog(page).getByRole("textbox", { name: "Reason (required)" });
const switchTo = (page: Page, role: string) => page.getByRole("group", { name: "View sample data as" }).getByRole("button", { name: role }).click();

test("officer proposes, a second person approves, and both reasons are in the audit trail", async ({ page }) => {
  await openAs(page, "officer1", `#/cases/${caseId(0)}`);
  await expect(page.locator("cds-progress-step[state=current]")).toHaveAttribute("label", "Officer decision");
  await page.getByRole("button", { name: "Approve", exact: true }).click();
  await reason(page).fill("Income and property papers checked");
  await dialog(page).getByRole("button", { name: "Submit decision" }).click();
  await expect(page.locator("cds-toast-notification")).toContainText("Decision submitted");
  await expect(page.locator("cds-progress-step[state=current]")).toHaveAttribute("label", "Sanction");

  await switchTo(page, "Sanction authority");
  await expect(page.getByText("Officer's reason: Income and property papers checked")).toBeVisible();
  await page.getByRole("button", { name: "Approve", exact: true }).click();
  await reason(page).fill("Within my sanction limit");
  await dialog(page).getByRole("button", { name: "Approve", exact: true }).click();
  await expect(page.locator("main .head").first()).toContainText("Decided");
  await expect(page.locator("cds-progress-step[state=complete]")).toHaveCount(6);

  await page.getByRole("tab", { name: "Audit trail" }).click();
  const approved = page.locator("cds-table-row", { hasText: "Within my sanction limit" });
  await expect(approved).toContainText("sanction1");
  await expect(approved).toContainText("Pending");
  await expect(approved).toContainText("Approved");
  await expect(page.locator("cds-table-row", { hasText: "Income and property papers checked" })).toContainText("officer1");
});

test("nothing is submitted without a reason, or with an identifier in it", async ({ page }) => {
  await openAs(page, "officer1", `#/cases/${caseId(0)}`);
  await page.getByRole("button", { name: "Approve", exact: true }).click();
  await expect(reason(page)).toBeFocused();
  await dialog(page).getByRole("button", { name: "Submit decision" }).click();
  await expect(dialog(page)).toContainText("Enter a reason of at least 5 characters.");
  await reason(page).fill("PAN ABCPX1234Z checked");
  await expect(dialog(page)).toContainText("Remove PAN, Aadhaar, account or phone numbers");
  await dialog(page).getByRole("button", { name: "Submit decision" }).click();
  await expect(dialog(page)).toHaveAttribute("open");
  await expectAccessible(page);
  await page.keyboard.press("Escape");
  await expect(dialog(page)).not.toHaveAttribute("open");
  await expect(page.locator("main .head").first()).toContainText("Ready for decision");
});

test("going against the recommendation also needs a reason code", async ({ page }) => {
  await openAs(page, "officer1", `#/cases/${caseId(0)}`);
  await page.getByRole("button", { name: "Reject", exact: true }).click();
  await expect(dialog(page)).toContainText("override the recommendation?");
  await reason(page).fill("Adverse report from the field visit");
  await dialog(page).getByRole("button", { name: "Submit decision" }).click();
  await expect(dialog(page)).toContainText("Choose a reason code.");
  await dialog(page).getByText("Adverse field information").click();
  await dialog(page).getByRole("button", { name: "Submit decision" }).click();
  await expect(page.locator("main .head").first()).toContainText("Pending approval");
});

test("rejecting returns the case to the officer", async ({ page }) => {
  await openAs(page, "sanction1", `#/cases/${caseId(1)}`);
  await page.getByRole("button", { name: "Reject", exact: true }).click();
  await expect(dialog(page)).toContainText("Each case returns to the loan officer.");
  await reason(page).fill("Salary slip is older than 3 months");
  await dialog(page).getByRole("button", { name: "Reject", exact: true }).click();
  await expect(page.locator("main .head").first()).toContainText("Ready for decision");
});

test("batch approval covers only waiting requests made by someone else", async ({ page }) => {
  await openAs(page, "sanction1", "#/queue");
  // 1043 is pending, 1044 is in progress, 1055 was requested by sanction1.
  for (const ref of ["LN-2026-1043", "LN-2026-1044", "LN-2026-1055"]) {
    await page.locator("cds-table-row", { hasText: ref }).getByRole("checkbox").check({ force: true });
  }
  await page.locator("cds-table-batch-actions").getByRole("button", { name: "Approve" }).click();
  await expect(dialog(page).getByRole("listitem")).toHaveCount(1);
  await expect(dialog(page)).toContainText("2 selected cases are not waiting for your approval");
  await reason(page).fill("Reviewed in the credit committee");
  await dialog(page).getByRole("button", { name: "Approve", exact: true }).click();
  await expect(page.locator("cds-table-row", { hasText: "LN-2026-1043" })).toContainText("Decided");
  await expect(page.locator("cds-table-row", { hasText: "LN-2026-1055" })).toContainText("Pending approval");
});

test("the maker of a request cannot decide it", async ({ page }) => {
  await openAs(page, "sanction1", "#/approvals");
  const own = page.locator("cds-table-row", { hasText: "LN-2026-1055" });
  await expect(own).toContainText("Your own request");
  await expect(own.getByRole("button")).toHaveCount(0);
});

test("an auditor sees approvals but has no way to decide them", async ({ page }) => {
  await openAs(page, "auditor1", "#/approvals");
  await expect(page.locator("cds-table-row").first()).toBeVisible();
  await expect(page.locator("cds-table-row").getByRole("button")).toHaveCount(0);
});
