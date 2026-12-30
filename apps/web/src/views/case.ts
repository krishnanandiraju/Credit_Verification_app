import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, demoControls, EndpointMissing, type Approval, type CaseDetail, type MaskedApplicant, type Outcome, type Recommendation, type Session, type Verification } from "../api";
import { keyFacts } from "../components/key-facts";
import { loanStages } from "../components/loan-stages";
import { errorNotice, toast } from "../components/notice";
import { statusTag } from "../components/status-tag";
import { askApproval, askDecision, expired } from "../decisions";
import { aadhaar, date, dateTime, humanise, inr, NONE, person } from "../format";
import { can } from "../permissions";

export const TABS = { profile: "Profile", documents: "Documents", verifications: "Field and desk checks", checks: "Credit checks", audit: "Audit trail" } as const;
export type TabName = keyof typeof TABS;

@customElement("cvp-case")
export class CaseView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @property() caseId = "";
  @property() tab: TabName = "profile";
  /** Opens one verification directly. */
  @property() item = "";
  @state() private case: CaseDetail | null = null;
  @state() private applicant: MaskedApplicant | null = null;
  @state() private rec: Recommendation | null = null;
  @state() private approval: Approval | null = null;
  /** Null while the server has no endpoint for these. */
  @state() private people: Verification[] | null = null;
  @state() private error: unknown = null;

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }

  private readonly load = async () => {
    try {
      this.case = await api.getCase(this.caseId);
      this.applicant ??= await api.getApplicant(this.case.applicantId);
      const { roles } = this.session;
      this.people = await api.listVerifications(this.caseId).catch((e) => { if (e instanceof EndpointMissing) return null; throw e; });
      this.rec = this.case.status === "READY_FOR_DECISION" && can.proposeDecision(roles) ? await api.recommendation(this.caseId) : null;
      this.approval = this.case.status === "PENDING_APPROVAL" && can.viewApprovals(roles)
        ? (await api.listApprovals()).find((a) => a.targetId === this.caseId) ?? null : null;
      this.error = null;
    } catch (e) {
      this.error = e;
    }
  };

  private readonly consent = async () => {
    try {
      await demoControls!.recordConsent(this.caseId);
      toast("Consent recorded", "Checks can start.");
      await this.load();
    } catch (e) { this.error = e; }
  };
  /** What this person can do about the decision right now. */
  private decisionPanel(c: CaseDetail) {
    const roles = this.session.roles;
    if (demoControls && c.status === "AWAITING_CONSENT" && can.runChecks(roles)) {
      return html`<section class="panel head" aria-label="Consent"><div><h2>Consent needed</h2>
        <p>No check can start until the applicant agrees to identity, credit bureau, income and field checks.</p></div>
        <cds-button size="sm" @click=${this.consent}>Record signed consent</cds-button></section>`;
    }
    if (this.rec) {
      const rec = this.rec;
      const button = (o: Outcome, label: string, kind: string) => html`<cds-button size="sm" kind=${kind} @click=${() => askDecision(c, rec, o, this.load)}>${label}</cds-button>`;
      return html`<section class="panel head" aria-label="Decision"><div><h2>Record a decision</h2>
        <p>Recommendation: ${statusTag(rec.outcome)} ${rec.reasons.map(humanise).join(", ")}</p></div>
        <div class="actions">${button("APPROVE", "Approve", "primary")}${button("REFER", "Refer", "tertiary")}${button("REJECT", "Reject", "danger-tertiary")}</div></section>`;
    }
    const a = this.approval;
    if (!a) return nothing;
    const p = a.payload as { outcome: string; recommendation: string; reasonCodes: string[]; notes?: string };
    const own = a.maker === this.session.userId;
    return html`<section class="panel head" aria-label="Decision"><div><h2>Decision waiting for approval</h2>
      <p>Proposed: ${statusTag(p.outcome)} by ${person(a.maker)}. Recommendation: ${humanise(p.recommendation)}.${p.reasonCodes.length ? ` Override: ${p.reasonCodes.map(humanise).join(", ")}.` : ""}</p>
      <p>${p.notes ? `Officer's reason: ${p.notes}` : "The server does not return the officer's reason yet."}</p><p>${expired(a) ? "Expired" : "Expires"} ${dateTime(a.expiresAt)} IST</p></div>
      ${!can.decideApproval(roles, a.type) || expired(a) ? nothing : own ? html`<p>You made this request, so another person must decide it.</p>` : html`<div class="actions">
        <cds-button size="sm" @click=${() => askApproval([a], true, 0, this.load)}>Approve</cds-button>
        <cds-button size="sm" kind="danger-tertiary" @click=${() => askApproval([a], false, 0, this.load)}>Reject</cds-button></div>`}</section>`;
  }
  private profile(c: CaseDetail, a: MaskedApplicant) {
    const allowed = can.revealPii(this.session.roles);
    const masked = (name: string, field: string, value: string) => html`<cvp-masked name=${name} field=${field} applicant=${a.id} masked=${value} ?allowed=${allowed && value !== NONE}></cvp-masked>`;
    return html`<div class="columns">
      <section class="panel"><h2>Applicant</h2>${keyFacts("Applicant", [
        ["Name", a.fullName], ["Date of birth", date(a.dateOfBirth)], ["Gender", { M: "Male", F: "Female", T: "Transgender" }[a.gender ?? ""] ?? NONE],
        ["PAN", masked("PAN", "pan", a.panMasked)], ["Aadhaar", html`<span class="mono">${aadhaar(a.aadhaarLast4)}</span>`],
        ["Mobile", masked("mobile number", "mobile", a.mobileMasked)],
        ["Account number", a.accountMasked ? masked("account number", "account", a.accountMasked) : "Not recorded by the server yet"], ["Address", a.address ?? NONE]])}
        <p class="sub">${allowed ? "Every reveal is written to the audit log. " : ""}The full Aadhaar number is never stored, so it cannot be shown.</p></section>
      <section class="panel"><h2>Application</h2>${keyFacts("Application", [
        ["Reference", c.reference ?? c.id], ["Product", humanise(c.product)], ["Amount", c.amount === undefined ? "Not recorded by the server yet" : inr(c.amount)],
        ["Branch", c.branch ?? NONE], ["Opened", dateTime(c.createdAt)], ["Status", statusTag(c.status)],
        ["Credit checks complete", `${c.checks.filter((k) => k.status === "SUCCEEDED").length} of ${c.checks.length}`], ...(c.details ?? [])])}</section></div>`;
  }
  private panel(c: CaseDetail, a: MaskedApplicant) {
    switch (this.tab) {
      case "documents": return html`<cvp-documents .session=${this.session} .case=${c} .applicant=${a}></cvp-documents>`;
      case "verifications": return html`<cvp-verifications .session=${this.session} .case=${c} item=${this.item} @cvp-changed=${this.load}></cvp-verifications>`;
      case "checks": return html`<cvp-checks .session=${this.session} .case=${c} @cvp-changed=${this.load}></cvp-checks>`;
      case "audit": return html`<cvp-audit .session=${this.session} caseId=${this.caseId}></cvp-audit>`;
      default: return this.profile(c, a);
    }
  }
  override render() {
    const { case: c, applicant: a } = this;
    const ready = c && a;
    // One heading element from loading to loaded, so keyboard focus placed on it is not lost.
    return html`<p class="back"><cds-link href="#/queue">Back to queue</cds-link></p><div class="head"><div><h1 tabindex="-1">${a?.fullName ?? "Application"}</h1>
        ${ready ? html`<p class="sub">${c.reference ?? c.id} ${statusTag(c.status)}</p>` : nothing}</div>
        ${ready ? this.facts(c) : nothing}</div>
      ${errorNotice(this.error)}
      ${ready ? this.body(c, a) : this.error ? nothing : html`<cds-inline-loading>Loading application</cds-inline-loading>`}`;
  }
  private facts(c: CaseDetail) {
    const v = this.people;
    const adverse = v?.filter((x) => x.outcome && x.outcome !== "POSITIVE").length ?? 0;
    const facts: [string, unknown][] = [["Amount", inr(c.amount)], ["Product", humanise(c.product)], ["Branch", c.branch ?? NONE]];
    if (v) facts.push(["Field and desk checks", `${v.filter((x) => x.outcome).length} of ${v.length} reviewed`], ["Adverse results", adverse]);
    return html`<dl class="facts">${facts.map(([k, x]) => html`<div><dt>${k}</dt><dd>${x}</dd></div>`)}</dl>`;
  }
  private tabLabel(k: string, label: string) {
    const waiting = k === "verifications" ? this.people?.filter((x) => x.status === "SUBMITTED").length : 0;
    return waiting ? `${label} (${waiting} to review)` : label;
  }
  private body(c: CaseDetail, a: MaskedApplicant) {
    return html`${loanStages(c.status)}${this.decisionPanel(c)}
      <cds-tabs class="case-tabs" value=${this.tab} @cds-tabs-selected=${(e: CustomEvent) => { location.hash = `#/cases/${this.caseId}/${e.detail.item.value}`; }}>
        ${Object.entries(TABS).map(([k, label]) => html`<cds-tab id="tab-${k}" target="panel-${k}" value=${k}>${this.tabLabel(k, label)}</cds-tab>`)}
      </cds-tabs>
      ${Object.keys(TABS).map((k) => html`<div id="panel-${k}" role="tabpanel" aria-labelledby="tab-${k}" ?hidden=${k !== this.tab}>${k === this.tab ? this.panel(c, a) : nothing}</div>`)}`;
  }
}
