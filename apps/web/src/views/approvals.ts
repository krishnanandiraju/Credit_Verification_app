import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type Approval, type Session } from "../api";
import type { Column } from "../components/data-table";
import { errorNotice } from "../components/notice";
import { statusTag } from "../components/status-tag";
import { askApproval, expired } from "../decisions";
import { humanise, inr, NONE, person, shortTime } from "../format";
import { can } from "../permissions";

@customElement("cvp-approvals")
export class ApprovalsView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @state() private rows: Approval[] | null = null;
  @state() private error: unknown = null;

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }

  private readonly load = async () => {
    try { this.rows = await api.listApprovals(); this.error = null; } catch (e) { this.error = e; }
  };
  private actions(a: Approval) {
    if (!can.decideApproval(this.session.roles, a.type)) return NONE;
    if (expired(a)) return "Submit it again";
    if (a.maker === this.session.userId) return "Your own request";
    const name = (a.payload.reference as string) ?? a.targetId;
    return html`<span class="actions tight">
      <cds-button size="xs" kind="ghost" @click=${() => askApproval([a], true, 0, this.load)}>Approve<span class="vh"> ${name}</span></cds-button>
      <cds-button size="xs" kind="danger-ghost" @click=${() => askApproval([a], false, 0, this.load)}>Reject<span class="vh"> ${name}</span></cds-button></span>`;
  }
  private get columns(): Column<Approval>[] {
    const p = (a: Approval) => a.payload as Record<string, never>;
    const isCase = (a: Approval) => a.type === "CASE_DECISION";
    return [
      { key: "item", label: "Item", value: (a) => (isCase(a) ? p(a).reference ?? a.targetId : `${humanise(a.type)}: ${a.targetId}`),
        render: (a) => (isCase(a) && can.readCases(this.session.roles) ? html`<cds-link href="#/cases/${a.targetId}">${p(a).reference ?? a.targetId}</cds-link>` : isCase(a) ? p(a).reference ?? a.targetId : `${humanise(a.type)}: ${a.targetId}`), wrap: true },
      { key: "applicant", label: "Applicant", value: (a) => p(a).applicantName ?? NONE },
      { key: "amount", label: "Amount", value: (a) => p(a).amount ?? null, render: (a) => inr(p(a).amount), numeric: true },
      { key: "outcome", label: "Proposed", value: (a) => (isCase(a) ? humanise(p(a).outcome) : p(a).enabled ? "Enable" : "Change"),
        render: (a) => (isCase(a) ? html`${statusTag(p(a).outcome)}${p(a).outcome === p(a).recommendation ? nothing : html`<cds-tag size="sm" type="magenta">Override</cds-tag>`}` : p(a).enabled ? "Enable" : "Change") },
      { key: "maker", label: "Requested by", value: (a) => person(a.maker) },
      { key: "expires", label: "Expires (IST)", value: (a) => a.expiresAt, render: (a) => html`${shortTime(a.expiresAt)}${expired(a) ? html`<cds-tag size="sm" type="red">Expired</cds-tag>` : nothing}` },
      { key: "actions", label: "Action", value: () => "", render: (a) => this.actions(a) },
    ];
  }
  override render() {
    return html`<div class="head"><div><h1 tabindex="-1">Approvals</h1><p class="sub">Requests waiting for a second person. You cannot decide your own request.</p></div>
        <cds-button kind="tertiary" size="sm" @click=${this.load}>Refresh</cds-button></div>
      <div class="stack">${errorNotice(this.error)}
        ${this.rows ? html`<cvp-data-table label="Pending approvals" searchLabel="Search approvals" emptyText="No requests are waiting." .columns=${this.columns} .rows=${this.rows} .rowId=${(a: Approval) => a.id}></cvp-data-table>`
        : this.error ? nothing : html`<cds-inline-loading>Loading approvals</cds-inline-loading>`}</div>`;
  }
}
