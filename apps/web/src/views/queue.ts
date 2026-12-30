import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type Approval, type CaseStatus, type CaseSummary, EndpointMissing, type Session } from "../api";
import type { Column } from "../components/data-table";
import { countTabs } from "../components/count-tabs";
import { dropdown } from "../components/dropdown";
import { errorNotice, toast } from "../components/notice";
import { statusTag } from "../components/status-tag";
import { askApproval, expired } from "../decisions";
import { ago, humanise, inr, NONE, shortTime } from "../format";
import { can } from "../permissions";

const STATUSES: CaseStatus[] = ["AWAITING_CONSENT", "IN_PROGRESS", "READY_FOR_DECISION", "PENDING_APPROVAL", "DECIDED"];
type FilterKey = "status" | "product" | "branch";

@customElement("cvp-queue")
export class QueueView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @state() private rows: CaseSummary[] | null = null;
  @state() private error: unknown = null;
  @state() private filters: Record<FilterKey, string> = { status: "", product: "", branch: "" };
  @state() private selected = new Set<string>();

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }

  private async load() {
    try {
      this.rows = await api.listCases();
      this.error = null;
    } catch (e) {
      this.error = e;
    }
  }
  private readonly columns: Column<CaseSummary>[] = [
    { key: "reference", label: "Application", value: (r) => r.reference, render: (r) => html`<cds-link href="#/cases/${r.id}">${r.reference}</cds-link>` },
    { key: "applicant", label: "Applicant", value: (r) => r.applicantName },
    { key: "product", label: "Product", value: (r) => humanise(r.product) },
    { key: "amount", label: "Amount", value: (r) => r.amount, render: (r) => inr(r.amount), numeric: true },
    { key: "status", label: "Status", value: (r) => humanise(r.status), render: (r) => statusTag(r.status) },
    { key: "checks", label: "Checks done", value: (r) => (r.progress ? r.progress.done / r.progress.total : null), render: (r) => this.progress(r) },
    { key: "updated", label: "Updated", value: (r) => Date.parse(r.updatedAt), render: (r) => html`<span title="${shortTime(r.updatedAt)} IST">${ago(r.updatedAt)}</span>` },
    { key: "assigned", label: "Assigned to", value: (r) => (r.assignedTo === this.session.username ? "You" : r.assignedTo ?? "Unassigned") },
    { key: "branch", label: "Branch", value: (r) => r.branch },
  ];
  private get filtered(): CaseSummary[] {
    return (this.rows ?? []).filter((r) => (Object.keys(this.filters) as FilterKey[]).every((k) => !this.filters[k] || r[k] === this.filters[k]));
  }
  private setFilter(k: FilterKey, value: string) {
    this.filters = { ...this.filters, [k]: value };
    // A hidden row must never be part of a batch action.
    this.selected = new Set();
  }
  private statusTabs() {
    const rows = this.rows!;
    return countTabs("Status", [["", "All", rows.length], ...STATUSES.map((k): [string, string, number] => [k, humanise(k), rows.filter((r) => r.status === k).length])],
      this.filters.status, (k) => this.setFilter("status", k));
  }
  private progress(r: CaseSummary) {
    const p = r.progress;
    if (!p) return NONE;
    return html`<span class="checks"><meter min="0" max=${p.total} value=${p.done} aria-label="Checks done"></meter>${p.done} of ${p.total}${p.adverse ? html`<cds-tag size="sm" type="red">${p.adverse} adverse</cds-tag>` : nothing}</span>`;
  }
  private filter(k: FilterKey, label: string) {
    const values = [...new Set((this.rows ?? []).map((r) => r[k]))].sort();
    return dropdown({ label, hideLabel: true, value: this.filters[k] || "ALL", select: (v) => this.setFilter(k, v === "ALL" ? "" : v),
      options: [["ALL", label], ...values.map((v): [string, string] => [v, k === "branch" ? v : humanise(v)])] });
  }
  private async assign() {
    const ids = [...this.selected];
    try {
      await api.assignToMe(ids);
      this.selected = new Set();
      await this.load();
      toast("Assigned to you", `${ids.length} ${ids.length === 1 ? "application" : "applications"}`);
    } catch (e) {
      this.error = e;
    }
  }
  private async decide(approve: boolean) {
    try {
      const pending: Approval[] = (await api.listApprovals()).filter((a) => a.type === "CASE_DECISION" && !expired(a) && a.maker !== this.session.userId && this.selected.has(a.targetId));
      if (!pending.length) {
        toast("Nothing to decide", "None of the selected applications is waiting for your approval.");
        return;
      }
      askApproval(pending, approve, this.selected.size - pending.length, () => { this.selected = new Set(); void this.load(); });
    } catch (e) {
      this.error = e;
    }
  }
  private get batch() {
    const roles = this.session.roles;
    if (can.decideApproval(roles, "CASE_DECISION")) {
      return html`<cds-button @click=${() => this.decide(true)}>Approve</cds-button><cds-button @click=${() => this.decide(false)}>Reject</cds-button>`;
    }
    return can.reviewDocuments(roles) ? html`<cds-button @click=${() => this.assign()}>Assign to me</cds-button>` : null;
  }
  private openById(e: Event) {
    e.preventDefault();
    const value = (this.querySelector("#case-id") as HTMLInputElement).value.trim();
    if (value) location.hash = `#/cases/${encodeURIComponent(value)}`;
  }

  override render() {
    return html`<div class="head"><div><h1 tabindex="-1">Application queue</h1><p class="sub">Loan applications in verification</p></div>
        <cds-button kind="tertiary" size="sm" @click=${this.load}>Refresh</cds-button></div>
      <div class="stack">
        ${errorNotice(this.error)}
        ${this.error instanceof EndpointMissing ? html`<form class="panel filters" @submit=${this.openById}>
          <cds-text-input id="case-id" size="sm" label="Open a case by its ID"></cds-text-input><cds-button size="sm" type="submit" @click=${this.openById}>Open</cds-button></form>` : nothing}
        ${this.rows ? html`<div>
          ${this.statusTabs()}
          <cvp-data-table label="Application queue" searchLabel="Search applications" .columns=${this.columns} .tools=${html`${this.filter("product", "All products")}${this.filter("branch", "All branches")}`} .rowHref=${(r: CaseSummary) => `#/cases/${r.id}`} .rows=${this.filtered} .rowId=${(r: CaseSummary) => r.id}
            .rowLabel=${(r: CaseSummary) => r.reference} .selected=${this.selected} .batchActions=${this.batch} emptyText="No applications match these filters."
            @cvp-selection=${(e: CustomEvent) => { this.selected = e.detail; }}></cvp-data-table></div>`
        : this.error ? nothing : html`<cds-inline-loading class="loading">Loading applications</cds-inline-loading>`}
      </div>`;
  }
}
