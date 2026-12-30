import AxeBuilder from "@axe-core/playwright";
import { expect, type Page } from "@playwright/test";

export const caseId = (n: number) => `00000001-0000-4000-8000-${String(n).padStart(12, "0")}`;

export async function openAs(page: Page, user: string, hash: string) {
  await page.addInitScript((u) => sessionStorage.setItem("demo-user", u), user);
  await page.goto("/" + hash);
  await expect(page.locator("main h1")).toBeVisible();
}
export async function expectAccessible(page: Page) {
  const r = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  expect(r.violations.map((v) => `${v.id}: ${v.nodes.map((n) => `${n.target.flat().join(" ")} ${n.any[0]?.message ?? ""}`).slice(0, 4).join(" | ")}`)).toEqual([]);
}
/** Chooses from one of Carbon's own menus. */
export async function pick(page: Page, label: string, option: string) {
  await page.getByRole("combobox", { name: label }).click();
  await page.getByRole("option", { name: option, exact: true }).click();
}
