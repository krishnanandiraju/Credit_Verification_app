import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type AuditEntry, type AuditVerification, type Session } from "../api";
import type { Column } from "../components/data-table";
import { errorNotice } from "../components/notice";
import { dateTime, humanise, NONE } from "../format";
import { can } from "../permissions";

/** Read-only. Used for the whole bank and, with caseId, as a tab on one application. */
@customElement("cvp-audit")
export class AuditView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @property() caseId = "";
  @state() private rows: AuditEntry[] | null = null;
  @state() private error: unknown = null;
  @state() private verification: AuditVerification | null = null;

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }

  private async load() {
    try { this.rows = await api.listAudit(this.caseId || undefined); } catch (e) { this.error = e; }
  }
  private async verify() {
    try { this.verification = await api.verifyAudit(); } catch (e) { this.error = e; }
  }
  private readonly columns: Column<AuditEntry>[] = [
    { key: "at", label: "Timestamp (IST)", value: (r) => r.at, render: (r) => dateTime(r.at) },
    { key: "actor", label: "User", value: (r) => r.actor },
    { key: "action", label: "Action", value: (r) => humanise(r.action) },
    { key: "target", label: "Record", value: (r) => r.target },
    { key: "before", label: "Before", value: (r) => (r.before ? humanise(r.before) : NONE) },
    { key: "after", label: "After", value: (r) => (r.after ? humanise(r.after) : NONE) },
    { key: "reason", label: "Reason", value: (r) => r.reason ?? NONE, wrap: true },
  ];
  override render() {
    const v = this.verification;
    const allowed = can.viewAuditLog(this.session.roles);
    return html`<div class="head"><div>
        ${this.caseId ? html`<h2>Audit trail</h2>` : html`<h1 tabindex="-1">Audit trail</h1>`}<p class="sub">Read-only. Entries cannot be edited or deleted.</p></div>
        ${allowed ? html`<cds-button kind="tertiary" size="sm" @click=${this.verify}>Verify audit chain</cds-button>` : nothing}</div>
      <div class="stack">
        ${errorNotice(this.error)}
        ${v ? html`<cds-inline-notification low-contrast open hide-close-button kind=${v.intact ? "success" : "error"}
          title=${v.intact ? "Audit chain is intact." : "Audit chain is broken."}
          subtitle=${v.intact ? `${v.events} entries checked.` : `First broken entry: ${v.firstBrokenSeq}.`}></cds-inline-notification>` : nothing}
        ${this.rows ? html`<cvp-data-table label="Audit trail" searchLabel="Search audit trail" .columns=${this.columns} .rows=${this.rows} .rowId=${(r: AuditEntry) => String(r.seq)}></cvp-data-table>`
        : this.error ? nothing : html`<cds-inline-loading>Loading audit trail</cds-inline-loading>`}
      </div>`;
  }
}
