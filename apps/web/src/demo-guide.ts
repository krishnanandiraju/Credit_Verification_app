import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { ROLE_LABEL, type Role } from "./permissions";
import { recall, remember } from "./storage";

/** Walks a presenter through one made-up application per loan type. Loaded only with the sample data. */
interface Step { user: string; who: string; tab: string; act: string; point: string }
export interface Scenario { key: string; name: string; title: string; caseNo: number; steps: Step[] }
const officer = (tab: string, act: string, point: string): Step => ({ user: "officer1", who: "Loan officer", tab, act, point });
const verifier = (tab: string, act: string, point: string): Step => ({ user: "verifier1", who: "Verifier", tab, act, point });
const approver = (tab: string, act: string, point: string): Step => ({ user: "sanction1", who: "Sanction authority", tab, act, point });
const auditor = (tab: string, act: string, point: string): Step => ({ user: "auditor1", who: "Auditor", tab, act, point });

export const SCENARIOS: Scenario[] = [
  { key: "personal", name: "Personal", title: "Personal loan: from application to approval", caseNo: 100, steps: [
    officer("checks", "Press Run on the PAN check.", "The app refuses, because the applicant has not given consent."),
    officer("checks", "Press Record signed consent. Then run the PAN check and the credit bureau check.", "Consent comes first, then the checks can start."),
    verifier("verifications", "Compare each of the 4 reports with the application and mark it Positive.", "The visit, employer, income and address reports all match."),
    officer("profile", "Press Approve, give a reason and submit.", "The app recommends, but a person makes the proposal."),
    approver("profile", "Press Approve and give a reason.", "A second person must agree before the loan is approved."),
    auditor("audit", "Read the trail, then press Verify audit chain.", "Every step shows who did it, when and why."),
  ] },
  { key: "business", name: "Business", title: "Business loan: promoter risk found", caseNo: 101, steps: [
    verifier("verifications", "Open Promoter background. Mark it Negative.", "The application says no court cases. The check found two, and a linked company with an overdue loan."),
    verifier("verifications", "Open Turnover. Mark it Refer.", "Sales in the GST returns are well below the declared sales."),
    officer("profile", "Read the recommendation. Press Reject, give a reason and submit.", "The credit score is good, but the background check changes the result."),
    approver("profile", "Press Approve to confirm the rejection.", "Rejecting a loan needs a second person too."),
  ] },
  { key: "housing", name: "Housing", title: "Housing loan: title problem found", caseNo: 102, steps: [
    officer("verifications", "Open Legal title search and Property valuation.", "The advocate found the seller's old mortgage still on record."),
    officer("profile", "Press Approve to see the warning, then Cancel.", "Going against the recommendation needs a reason code and is marked as an override."),
    officer("profile", "Press Refer, give a reason and submit.", "The loan waits until the old mortgage is released."),
    approver("profile", "Read the officer's reason and press Approve.", "The bank avoids lending on a disputed title."),
  ] },
  { key: "vehicle", name: "Vehicle", title: "Vehicle loan: the approver stops an override", caseNo: 103, steps: [
    approver("profile", "Read the waiting decision.", "The officer wants to approve against the recommendation."),
    approver("verifications", "Open Used vehicle valuation.", "The car is worth less than the loan and has run more than double the declared distance."),
    approver("profile", "Press Reject and give a reason.", "The case goes back to the officer. Nothing is approved."),
    auditor("audit", "Find the override and the rejection.", "Both people's reasons are on record."),
  ] },
  { key: "education", name: "Education", title: "Education loan: an auditor's review", caseNo: 104, steps: [
    auditor("verifications", "Open each check.", "The institution, admission papers and co-applicant were all checked."),
    auditor("profile", "Point to the masked PAN and mobile number.", "An auditor can review the case without seeing full identity numbers."),
    auditor("audit", "Press Verify audit chain.", "The app checks whether any entry was changed or removed."),
  ] },
];
const SAVED = "demo-guide";

/** Everything that is not part of the product sits in this bar: who you are viewing as, and the walkthroughs. */
@customElement("cvp-demo-dock")
export class DemoDock extends LitElement {
  @property({ attribute: false }) users: { username: string; role: string }[] = [];
  @property() user = "";
  @state() private key = "";
  @state() private at = 0;
  @state() private collapsed = recall(SAVED, true) === "hidden";
  protected override createRenderRoot() { return this; }

  private send(name: string, detail?: unknown) { this.dispatchEvent(new CustomEvent(name, { detail })); }
  private go(key: string, at: number) {
    this.key = key;
    this.at = at;
    const s = SCENARIOS.find((x) => x.key === key);
    const step = s?.steps[at];
    if (s && step) this.send("cvp-guide-step", { user: step.user, hash: `#/cases/00000001-0000-4000-8000-${String(s.caseNo).padStart(12, "0")}/${step.tab}` });
  }
  private show(visible: boolean) {
    this.collapsed = !visible;
    remember(SAVED, visible ? "" : "hidden", true);
  }
  private readonly pick = (label: string, short: string, items: [string, string][], active: string, select: (k: string) => void) => html`<div class="pick" role="group" aria-label=${label}><span aria-hidden="true">${short}</span>
    ${items.map(([k, text]) => html`<button type="button" aria-pressed=${k === active ? "true" : "false"} @click=${() => select(k)}>${text}</button>`)}</div>`;

  override render() {
    if (this.collapsed) return html`<section class="dock small" aria-label="Sample data controls"><button type="button" @click=${() => this.show(true)}>Show sample controls</button></section>`;
    const s = SCENARIOS.find((x) => x.key === this.key);
    const step = s?.steps[this.at];
    return html`<section class="dock" aria-label="Sample data controls">
      ${s && step ? html`<div class="step"><div aria-live="polite"><h2>${s.title}</h2><p><strong>Step ${this.at + 1} of ${s.steps.length}, ${step.who}.</strong> ${step.act}</p><p class="sub">${step.point}</p></div>
        <div class="actions"><cds-button size="sm" kind="ghost" @click=${() => this.go("", 0)}>End</cds-button>
          <cds-button size="sm" kind="secondary" ?disabled=${this.at === 0} @click=${() => this.go(this.key, this.at - 1)}>Back</cds-button>
          <cds-button size="sm" ?disabled=${this.at === s.steps.length - 1} @click=${() => this.go(this.key, this.at + 1)}>Next step</cds-button></div></div>` : nothing}
      <div class="row">
        ${this.pick("View sample data as", "View as", this.users.map((u) => [u.username, ROLE_LABEL[u.role as Role]]), this.user, (u) => this.send("cvp-dock-user", u))}
        ${this.pick("Walk through a loan", "Walk through", SCENARIOS.map((x) => [x.key, x.name]), this.key, (k) => this.go(k, 0))}
        <div class="pick end"><button type="button" @click=${() => { this.key = ""; this.send("cvp-guide-reset"); }}>Start over</button><button type="button" @click=${() => this.show(false)}>Hide</button></div>
      </div></section>`;
  }
}
