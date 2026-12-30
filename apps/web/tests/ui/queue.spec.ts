import { expect, type Page, test } from "@playwright/test";
import { openAs, pick } from "./helpers";

const rows = (page: Page) => page.locator("cds-table-row");
const total = (page: Page) => page.locator("cvp-data-table [role=status]");
const status = (page: Page, name: RegExp) => page.getByRole("group", { name: "Status" }).getByRole("button", { name }).click();

test("searches across every page, not only the visible one", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await expect(total(page)).toHaveText("59 rows");
  await expect(rows(page)).toHaveCount(20);
  await page.getByRole("searchbox", { name: "Search applications" }).fill("LN-2026-1090");
  await expect(rows(page)).toHaveCount(1);
  await expect(rows(page)).toContainText("LN-2026-1090");
  await page.getByRole("searchbox", { name: "Search applications" }).fill("no such person");
  await expect(page.getByText("No rows match your search.")).toBeVisible();
});

test("filters by status and product together", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await status(page, /Pending approval/);
  await expect(total(page)).toHaveText("13 rows");
  await pick(page, "All products", "Education loan");
  const texts = await rows(page).allInnerTexts();
  expect(texts.length).toBeGreaterThan(0);
  for (const t of texts) expect(t).toMatch(/Education loan[\s\S]*Pending approval/);
});

test("sorts amounts as numbers over the whole list", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  const amounts = async () => (await rows(page).locator("cds-table-cell.num").allInnerTexts()).map((t) => Number(t.replace(/[₹,]/g, "")));
  const all: number[] = [];
  await page.getByRole("button", { name: "Amount" }).click();
  await expect(page.locator("cds-table-header-cell[data-key=amount]")).toHaveAttribute("aria-sort", "ascending");
  for (let i = 0; i < 3; i++) {
    if (i) await page.getByRole("button", { name: "Next page" }).click();
    await expect(page.locator(".pager")).toContainText(`${i * 20 + 1}–`);
    all.push(...(await amounts()));
  }
  expect(all).toHaveLength(59);
  expect(all).toEqual([...all].sort((a, b) => a - b));
});

test("shows Indian number grouping", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await expect(rows(page).first()).toContainText("₹4,50,000");
});

test("assigns selected applications in one action", async ({ page }) => {
  await openAs(page, "verifier1", "#/queue");
  await status(page, /Awaiting consent/);
  await rows(page).nth(0).getByRole("checkbox").check({ force: true });
  await rows(page).nth(1).getByRole("checkbox").check({ force: true });
  await expect(page.locator("cds-table-batch-actions")).toContainText("2 items selected");
  await page.getByRole("button", { name: "Assign to me" }).click();
  await expect(page.locator("cds-toast-notification")).toContainText("2 applications");
  await expect(rows(page).nth(0)).toContainText("You");
  await expect(rows(page).nth(1)).toContainText("You");
});

test("changing a filter clears the selection so hidden rows are never acted on", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await rows(page).nth(0).getByRole("checkbox").check({ force: true });
  await status(page, /Decided/);
  await expect(page.locator("cds-table-batch-actions")).not.toHaveAttribute("active");
  await status(page, /All/);
  await expect(rows(page).nth(0).getByRole("checkbox")).not.toBeChecked();
});

test("an auditor gets a read-only queue", async ({ page }) => {
  await openAs(page, "auditor1", "#/queue");
  await expect(rows(page)).toHaveCount(20);
  await expect(page.getByRole("checkbox")).toHaveCount(0);
});

test("an application opens with the keyboard alone", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await expect(rows(page)).toHaveCount(20);
  await page.getByRole("searchbox", { name: "Search applications" }).focus();
  const focused = () => page.evaluate(() => document.activeElement?.textContent?.trim() ?? "");
  for (let i = 0; i < 25 && (await focused()) !== "LN-2026-1101"; i++) await page.keyboard.press("Tab");
  expect(await focused()).toBe("LN-2026-1101");
  await page.keyboard.press("Enter");
  await expect(page.locator("main h1")).toHaveText("Kiran Wagh");
  await expect(page.locator("main h1")).toBeFocused();
});

test("a click anywhere on a row opens the application", async ({ page }) => {
  await openAs(page, "officer1", "#/queue");
  await rows(page).nth(1).getByText("Business loan").click();
  await expect(page.locator("main h1")).toHaveText("Nilesh Gokhale");
});

test("no menu falls back to the browser's own list", async ({ page }) => {
  for (const hash of ["#/queue", "#/verifications", "#/cases/00000001-0000-4000-8000-000000000100/documents"]) {
    await openAs(page, "verifier1", hash);
    await expect(page.locator("cds-inline-loading")).toHaveCount(0);
    await expect(page.locator("select")).toHaveCount(0);
  }
});
