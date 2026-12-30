import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type BureauResult, type CaseDetail, type Check, type CheckResult, type KycResult, type Session } from "../api";
import type { Column } from "../components/data-table";
import { keyFacts } from "../components/key-facts";
import { errorNotice, toast } from "../components/notice";
import { statusTag } from "../components/status-tag";
import { date, dateTime, humanise, inr, NONE } from "../format";
import { can } from "../permissions";

const KIND: Record<Check["kind"], string> = { BUREAU: "Credit bureau", KYC: "PAN check", AADHAAR: "Aadhaar OTP", ACCOUNT_AGGREGATOR: "Bank statements" };

@customElement("cvp-checks")
export class ChecksView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @property({ attribute: false }) case!: CaseDetail;
  @state() private error: unknown = null;
  @state() private busy = "";
  @state() private confirming: Check | null = null;
  @state() private shown: { check: Check; result: CheckResult } | null = null;

  protected override createRenderRoot() { return this; }

  private async run(k: Check) {
    this.confirming = null;
    this.busy = k.id;
    this.error = null;
    try {
      const r = await api.runCheck(this.case.id, k.id);
      if (r.status === "SUCCEEDED") toast("Check complete", KIND[k.kind]);
    } catch (e) {
      this.error = e;
    } finally {
      this.busy = "";
      this.dispatchEvent(new CustomEvent("cvp-changed", { bubbles: true }));
    }
  }
  private async view(k: Check) {
    this.error = null;
    try { this.shown = { check: k, result: await api.checkResult(this.case.id, k.id) }; } catch (e) { this.error = e; }
  }
  private action(k: Check) {
    if (k.status === "SUCCEEDED") return html`<cds-button size="xs" kind="ghost" @click=${() => this.view(k)}>View result<span class="vh"> of ${KIND[k.kind]}</span></cds-button>`;
    if (k.status === "OUTCOME_UNKNOWN") return "Confirm with the bureau before pulling again";
    if (!["PENDING", "FAILED_RETRYABLE"].includes(k.status) || !can.runChecks(this.session.roles)) return NONE;
    if (k.kind === "AADHAAR" || k.kind === "ACCOUNT_AGGREGATOR") return "Needs the applicant; screen not built";
    return html`<cds-button size="xs" kind="tertiary" ?disabled=${this.busy !== ""} @click=${() => (k.kind === "BUREAU" ? (this.confirming = k) : this.run(k))}>${this.busy === k.id ? "Running" : "Run"}<span class="vh"> ${KIND[k.kind]}</span></cds-button>`;
  }
  private columns: Column<Check>[] = [
    { key: "kind", label: "Check", value: (k) => KIND[k.kind] },
    { key: "provider", label: "Provider", value: (k) => humanise(k.provider) },
    { key: "mandatory", label: "Required", value: (k) => (k.mandatory ? "Yes" : "No") },
    { key: "status", label: "Status", value: (k) => humanise(k.status), render: (k) => statusTag(k.status) },
    { key: "attempts", label: "Attempts", value: (k) => k.attempts, numeric: true },
    { key: "done", label: "Completed (IST)", value: (k) => k.completedAt, render: (k) => dateTime(k.completedAt) },
    { key: "error", label: "Message", value: (k) => k.lastErrorMessage ?? NONE, wrap: true },
    { key: "action", label: "Action", value: () => "", render: (k) => this.action(k) },
  ];
  private result() {
    if (!this.shown) return nothing;
    const { check, result } = this.shown;
    if (check.kind === "KYC") {
      const k = result as KycResult;
      return html`<section class="panel"><h2>PAN check result</h2>${keyFacts("PAN check result", [["Valid", k.valid ? "Yes" : "No"], ["Name match", `${k.nameMatchScore} of 100`], ["PAN status", humanise(k.status ?? "")]])}</section>`;
    }
    if (check.kind !== "BUREAU") return html`<section class="panel"><h2>${KIND[check.kind]} result</h2><p>Completed. Only the last 4 digits and a reference are stored.</p></section>`;
    const b = result as BureauResult;
    const worst = (dpd: (number | null)[]) => Math.max(0, ...dpd.map((d) => d ?? 0));
    const cols: Column<BureauResult["accounts"][number]>[] = [
      { key: "type", label: "Loan type", value: (a) => humanise(a.productType ?? "") }, { key: "lender", label: "Lender", value: (a) => a.lenderType },
      { key: "opened", label: "Opened", value: (a) => a.opened, render: (a) => date(a.opened) },
      { key: "sanctioned", label: "Sanctioned", value: (a) => a.sanctioned, render: (a) => inr(a.sanctioned), numeric: true },
      { key: "balance", label: "Balance", value: (a) => a.currentBalance, render: (a) => inr(a.currentBalance), numeric: true },
      { key: "overdue", label: "Overdue", value: (a) => a.overdue, render: (a) => inr(a.overdue), numeric: true },
      { key: "dpd", label: "Worst days past due", value: (a) => worst(a.dpd36), numeric: true },
    ];
    return html`<section class="stack"><h2>Bureau report</h2>${keyFacts("Bureau summary", [["Score", b.score ?? "No score"], ["Alerts", b.alerts.length ? b.alerts.map(humanise).join(", ") : "None"], ["Accounts", b.accounts.length]])}
      <cvp-data-table label="Bureau accounts" searchLabel="Search accounts" .columns=${cols} .rows=${b.accounts} .rowId=${(a: BureauResult["accounts"][number]) => a.productType + a.opened + a.sanctioned}></cvp-data-table></section>`;
  }
  override render() {
    return html`<div class="stack">${errorNotice(this.error)}
      <cvp-data-table label="Checks" searchLabel="Search checks" .columns=${[...this.columns]} .rows=${this.case.checks} .rowId=${(k: Check) => k.id}></cvp-data-table>
      ${this.result()}
      <cds-modal size="xs" ?open=${this.confirming !== null} prevent-close-on-click-outside @cds-modal-closed=${() => { this.confirming = null; }}>
        <cds-modal-header><cds-modal-close-button close-button-label="Close"></cds-modal-close-button><cds-modal-heading>Pull the credit report?</cds-modal-heading></cds-modal-header>
        <cds-modal-body><p>This is recorded as a hard enquiry on the applicant's credit history. It cannot be undone.</p></cds-modal-body>
        <cds-modal-footer><cds-modal-footer-button kind="secondary" data-modal-close>Cancel</cds-modal-footer-button>
          <cds-modal-footer-button @click=${() => this.confirming && this.run(this.confirming)}>Pull report</cds-modal-footer-button></cds-modal-footer>
      </cds-modal></div>`;
  }
}
