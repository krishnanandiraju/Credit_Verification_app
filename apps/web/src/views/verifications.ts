import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type CaseDetail, type Session, type Verification, type VerificationOutcome } from "../api";
import type { Column } from "../components/data-table";
import { errorNotice, toast } from "../components/notice";
import { askReason } from "../components/reason-modal";
import { statusTag } from "../components/status-tag";
import { dateTime, humanise, shortTime } from "../format";
import { can } from "../permissions";

const REPORT: Record<Verification["status"], string> = {
  REQUESTED: "Waiting for consent", ALLOCATED: "Report not received", SUBMITTED: "Report to review", COMPLETED: "Reviewed", CANCELLED: "Cancelled",
};
const CONFIRM: Record<VerificationOutcome, { button: string; heading: string; consequence: string; kind: string }> = {
  POSITIVE: { button: "Positive", heading: "Mark this check positive?", consequence: "You confirm that the report supports the application.", kind: "primary" },
  REFER: { button: "Refer", heading: "Refer this check?", consequence: "The loan officer will see that the report differs from the application.", kind: "tertiary" },
  UNABLE_TO_VERIFY: { button: "Unable to verify", heading: "Mark as unable to verify?", consequence: "The loan officer will see that this could not be confirmed.", kind: "tertiary" },
  NEGATIVE: { button: "Negative", heading: "Mark this check negative?", consequence: "The loan officer will see an adverse result. Approving after this is an override.", kind: "danger-tertiary" },
};
const overdue = (v: Verification) => ["ALLOCATED", "SUBMITTED"].includes(v.status) && Date.parse(v.dueAt) < Date.now();
const differences = (v: Verification) => v.findings?.filter((f) => !f.match).length ?? 0;
const resultTag = (v: Verification) => (v.outcome ? statusTag(v.outcome) : html`<cds-tag size="sm" type=${v.status === "SUBMITTED" ? "cyan" : "gray"}>${REPORT[v.status]}</cds-tag>`);

/** One application: each check with what the applicant said beside what the report found. */
@customElement("cvp-verifications")
export class VerificationsView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @property({ attribute: false }) case!: CaseDetail;
  @property() item = "";
  @state() private rows: Verification[] | null = null;
  @state() private error: unknown = null;
  @state() private current = "";

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }
  override updated(changed: Map<string, unknown>) {
    if (changed.has("item") && this.item && this.rows?.some((v) => v.id === this.item)) this.current = this.item;
    if (changed.get("case")) void this.load(); // consent or a decision elsewhere on the page changed the case
  }
  private async load() {
    try {
      this.rows = await api.listVerifications(this.case.id);
      const wanted = this.current || this.item;
      this.current = (this.rows.find((v) => v.id === wanted) ?? this.rows.find((v) => v.status === "SUBMITTED") ?? this.rows[0])?.id ?? "";
    } catch (e) {
      this.error = e;
    }
  }
  private complete(v: Verification, outcome: VerificationOutcome) {
    const c = CONFIRM[outcome];
    askReason({
      label: `${v.reference}, ${v.label}`, heading: c.heading, consequence: c.consequence, confirm: "Confirm", danger: outcome === "NEGATIVE",
      submit: async (reason) => {
        await api.completeVerification(v.id, outcome, reason);
        this.current = this.rows?.find((x) => x.status === "SUBMITTED" && x.id !== v.id)?.id ?? v.id;
        await this.load();
        toast("Check reviewed", `${v.label}: ${humanise(outcome)}`);
        this.dispatchEvent(new CustomEvent("cvp-changed", { bubbles: true }));
      },
    });
  }
  private readonly columns: Column<NonNullable<Verification["findings"]>[number]>[] = [
    { key: "item", label: "Point checked", value: (f) => f.item, wrap: true },
    { key: "application", label: "Application says", value: (f) => f.application, wrap: true },
    { key: "report", label: "Report found", value: (f) => f.report, wrap: true },
    { key: "match", label: "Result", value: (f) => (f.match ? "Matches" : "Differs"), render: (f) => html`<cds-tag size="sm" type=${f.match ? "green" : "red"}>${f.match ? "Matches" : "Differs"}</cds-tag>` },
  ];
  private detail(v: Verification) {
    const n = differences(v);
    return html`<section class="stack" aria-label=${v.label}>
      <div class="panel head"><div><h2>${v.label}</h2><p>${v.mode} by ${v.assignee}</p>
        <p class="sub">Due ${shortTime(v.dueAt)} IST${overdue(v) ? html` <cds-tag size="sm" type="red">Overdue</cds-tag>` : nothing}</p></div>
        <div>${resultTag(v)}</div></div>
      ${v.findings ? html`<p>${n ? `${n} of ${v.findings.length} points differ from the application.` : `All ${v.findings.length} points match the application.`}</p>
        <cvp-data-table label=${`${v.label} report`} searchLabel="Search this report" compact .columns=${this.columns} .rows=${v.findings} .rowId=${(f: { item: string }) => f.item}></cvp-data-table>`
      : html`<p class="empty">${v.status === "REQUESTED" ? "This check starts after the applicant gives consent." : v.status === "CANCELLED" ? "Cancelled because the application was withdrawn." : "The report has not arrived yet."}</p>`}
      ${v.outcome ? html`<div class="review-bar standalone"><span>${humanise(v.outcome)} by ${v.completedBy}, ${dateTime(v.completedAt)} IST. Reason: ${v.reason}</span></div>`
      : v.status === "SUBMITTED" && can.completeVerification(this.session.roles) ? html`<div class="review-bar standalone"><span>Your result</span><div class="actions" role="group" aria-label="Result of this check">
          ${(Object.keys(CONFIRM) as VerificationOutcome[]).map((o) => html`<cds-button size="sm" kind=${CONFIRM[o].kind} @click=${() => this.complete(v, o)}>${CONFIRM[o].button}</cds-button>`)}</div></div>`
      : v.status === "SUBMITTED" ? html`<p>A verifier has to review this report.</p>` : nothing}</section>`;
  }
  override render() {
    const v = this.rows?.find((x) => x.id === this.current);
    return html`<div class="stack">${errorNotice(this.error)}
      ${this.rows === null ? (this.error ? nothing : html`<cds-inline-loading>Loading checks</cds-inline-loading>`) : html`<div class="doc-layout">
        <nav class="doc-list" aria-label="Field and desk checks">${this.rows.map((x) => html`<button type="button" aria-current=${x.id === this.current ? "true" : "false"} @click=${() => { this.current = x.id; }}>
          <span>${x.label}</span><span>${x.assignee}</span>${resultTag(x)}</button>`)}</nav>
        ${v ? this.detail(v) : html`<p class="empty">No field or desk checks for this application.</p>`}</div>`}</div>`;
  }
}

/** Every open check across applications: the verification team's daily list. */
@customElement("cvp-worklist")
export class WorklistView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @state() private rows: Verification[] | null = null;
  @state() private error: unknown = null;
  @state() private show = "SUBMITTED";

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }
  private async load() {
    try { this.rows = await api.listVerifications(); this.error = null; } catch (e) { this.error = e; }
  }
  private readonly columns: Column<Verification>[] = [
    { key: "label", label: "Check", value: (v) => v.label, render: (v) => html`<cds-link href="#/cases/${v.caseId}/verifications/${v.id}">${v.label}</cds-link>` },
    { key: "reference", label: "Application", value: (v) => v.reference },
    { key: "applicant", label: "Applicant", value: (v) => v.applicantName },
    { key: "due", label: "Due (IST)", value: (v) => Date.parse(v.dueAt), render: (v) => html`${shortTime(v.dueAt)}${overdue(v) ? html` <cds-tag size="sm" type="red">Overdue</cds-tag>` : nothing}` },
    { key: "status", label: "Status", value: (v) => (v.outcome ? humanise(v.outcome) : REPORT[v.status]), render: resultTag },
    { key: "differs", label: "Differences", value: (v) => (v.findings ? differences(v) : null), numeric: true },
    { key: "assignee", label: "Done by", value: (v) => v.assignee },
    { key: "product", label: "Product", value: (v) => humanise(v.product) },
  ];
  private static readonly FILTERS: [string, string, (v: Verification) => boolean][] = [
    ["SUBMITTED", "Reports to review", (v) => v.status === "SUBMITTED"],
    ["ALLOCATED", "Waiting for a report", (v) => v.status === "ALLOCATED"],
    ["OVERDUE", "Overdue", overdue],
    ["COMPLETED", "Reviewed", (v) => v.status === "COMPLETED"],
  ];
  override render() {
    const rows = this.rows;
    const f = WorklistView.FILTERS.find(([k]) => k === this.show)!;
    return html`<div class="head"><div><h1 tabindex="-1">Field and desk checks</h1><p class="sub">Visits, calls, document, legal and valuation checks across all applications</p></div></div>
      <div class="stack">${errorNotice(this.error)}
        ${rows ? html`<div class="filters"><cds-select size="sm" label-text="Show" .value=${this.show} @cds-select-selected=${(e: CustomEvent) => { this.show = e.detail.value; }}>
            ${WorklistView.FILTERS.map(([k, label, test]) => html`<cds-select-item value=${k}>${label} (${rows.filter(test).length})</cds-select-item>`)}</cds-select></div>
          <cvp-data-table label="Field and desk checks" searchLabel="Search checks" emptyText="No checks here." .columns=${this.columns} .rows=${rows.filter(f[2]).sort((a, b) => a.dueAt.localeCompare(b.dueAt))} .rowId=${(v: Verification) => v.id}></cvp-data-table>`
        : this.error ? nothing : html`<cds-inline-loading>Loading checks</cds-inline-loading>`}</div>`;
  }
}
