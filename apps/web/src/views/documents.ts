import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, ApiError, type CaseDetail, type CaseDocument, type DocumentStatus, type MaskedApplicant, type Session } from "../api";
import { dropdown } from "../components/dropdown";
import { keyFacts } from "../components/key-facts";
import { errorNotice, toast } from "../components/notice";
import { askReason } from "../components/reason-modal";
import { statusTag } from "../components/status-tag";
import { aadhaar, date, dateTime, humanise, inr, NONE } from "../format";
import { can } from "../permissions";

const TYPES = ["PAN_CARD", "MASKED_AADHAAR", "SALARY_SLIP", "BANK_STATEMENT", "GST_RETURN", "PROPERTY_PAPER", "RC_BOOK", "VEHICLE_INSURANCE", "VALUATION_CERTIFICATE", "ADMISSION_LETTER", "FEE_STRUCTURE", "MARKSHEET", "OTHER"];
const ACCEPT = ".pdf,.jpg,.jpeg,.png";
const MIMES = ["application/pdf", "image/jpeg", "image/png"];
const MAX_BYTES = 5 * 1024 * 1024;
const REVIEW: Record<Exclude<DocumentStatus, "PENDING">, { button: string; heading: string; consequence: string }> = {
  VERIFIED: { button: "Verified", heading: "Mark as verified?", consequence: "You confirm that this document is genuine and matches the application." },
  REJECTED: { button: "Rejected", heading: "Reject this document?", consequence: "The document will not count. The applicant has to give a new one." },
  NEEDS_INFO: { button: "Needs info", heading: "Ask for more information?", consequence: "The document stays open until the missing information arrives." },
};

@customElement("cvp-documents")
export class DocumentsView extends LitElement {
  @property({ attribute: false }) session!: Session;
  @property({ attribute: false }) case!: CaseDetail;
  @property({ attribute: false }) applicant!: MaskedApplicant;
  @state() private docs: CaseDocument[] | null = null;
  @state() private error: unknown = null;
  @state() private current = "";
  /** Right pane: "DATA" = application data, otherwise another document. */
  @state() private compare = "DATA";
  @state() private zoom = 100;
  @state() private type = TYPES[0]!;
  @state() private busy = false;

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); void this.load(); }

  /** Carbon's hidden file input has no accessible name. */
  override updated() {
    const button = this.querySelector<LitElement>("cds-file-uploader-button");
    void button?.updateComplete.then(() => button.shadowRoot?.querySelector("input")?.setAttribute("aria-label", "Document file"));
  }

  private async load() {
    try {
      this.docs = await api.listDocuments(this.case.id);
      if (!this.docs.some((d) => d.id === this.current)) this.current = this.docs[0]?.id ?? "";
    } catch (e) {
      this.error = e;
    }
  }
  private async upload(e: CustomEvent) {
    const file = (e.detail.addedFiles as File[])[0];
    this.error = null;
    if (!file || !MIMES.includes(file.type)) { this.error = new ApiError("FILE_TYPE", "use a PDF, JPG or PNG file"); return; }
    if (file.size > MAX_BYTES) { this.error = new ApiError("FILE_TOO_LARGE", "the file is larger than 5 MB"); return; }
    this.busy = true;
    try {
      await api.uploadDocument(this.case.id, this.type, file);
      await this.load();
      this.current = this.docs?.at(-1)?.id ?? "";
      toast("Document uploaded", file.name);
    } catch (x) {
      this.error = x;
    } finally {
      this.busy = false;
    }
  }
  private review(d: CaseDocument, status: Exclude<DocumentStatus, "PENDING">) {
    const r = REVIEW[status];
    askReason({
      label: `${humanise(d.type)}, ${d.name}`, heading: r.heading, consequence: r.consequence, confirm: "Confirm", danger: status === "REJECTED",
      submit: async (reason) => {
        await api.reviewDocument(this.case.id, d.id, status, reason);
        await this.load();
        toast("Review saved", `${humanise(d.type)}: ${humanise(status)}`);
      },
    });
  }
  private page(d: CaseDocument) {
    return html`<div class="pane-body" tabindex="0" role="region" aria-label=${`${humanise(d.type)} page`}>
      ${d.sample ? html`<div class="sheet" style="zoom:${this.zoom / 100}"><h3>${d.sample.title}</h3><p>${d.sample.note}</p><hr />${d.sample.lines.map((l) => html`<p class="line">${l}</p>`)}<span class="mark" aria-hidden="true">${d.sample.mark}</span></div>`
      : d.mime === "application/pdf" ? html`<iframe title=${d.name} src=${d.url}></iframe>` : html`<img src=${d.url} alt=${`Scan of ${humanise(d.type)}, ${d.name}`} style="inline-size:${this.zoom}%" />`}</div>`;
  }
  private viewer(d: CaseDocument) {
    const other = this.docs!.find((x) => x.id === this.compare && x.id !== d.id);
    const a = this.applicant;
    return html`<div>
      <div class="viewer">
        <section class="pane" aria-label="Document"><div class="pane-head"><h2>${humanise(d.type)}</h2><span class="actions">
          <cds-button size="xs" kind="ghost" ?disabled=${this.zoom <= 50} @click=${() => { this.zoom -= 25; }}>Zoom out</cds-button><span>${this.zoom}%</span>
          <cds-button size="xs" kind="ghost" ?disabled=${this.zoom >= 300} @click=${() => { this.zoom += 25; }}>Zoom in</cds-button></span></div>${this.page(d)}</section>
        <section class="pane" aria-label="Compare with"><div class="pane-head">
          ${dropdown({ label: "Compare with", value: other ? this.compare : "DATA", select: (v) => { this.compare = v; },
            options: [["DATA", "Application data"], ...this.docs!.filter((x) => x.id !== d.id).map((x): [string, string] => [x.id, humanise(x.type)])] })}</div>
          ${other ? this.page(other) : html`<div class="pane-body" tabindex="0" role="region" aria-label="Application data"><div class="pad">${keyFacts("Application data", [
            ["Name", a.fullName], ["Date of birth", date(a.dateOfBirth)],
            ["PAN", html`<cvp-masked name="PAN" field="pan" applicant=${a.id} masked=${a.panMasked} ?allowed=${can.revealPii(this.session.roles)}></cvp-masked>`],
            ["Aadhaar", html`<span class="mono">${aadhaar(a.aadhaarLast4)}</span>`], ["Address", a.address ?? NONE], ["Amount", inr(this.case.amount)]])}</div></div>`}
        </section>
      </div>
      <div class="review-bar"><div>${statusTag(d.status)} ${d.reviewReason ? html`<span>Reason: ${d.reviewReason}</span>` : html`<span>Not reviewed yet</span>`}</div>
        ${can.reviewDocuments(this.session.roles) ? html`<div class="actions" role="group" aria-label="Review this document">
          ${(["VERIFIED", "NEEDS_INFO", "REJECTED"] as const).map((s) => html`<cds-button size="sm" kind=${{ VERIFIED: "primary", NEEDS_INFO: "tertiary", REJECTED: "danger-tertiary" }[s]} @click=${() => this.review(d, s)}>${REVIEW[s].button}</cds-button>`)}
        </div>` : nothing}</div></div>`;
  }
  override render() {
    const d = this.docs?.find((x) => x.id === this.current);
    const canUpload = this.docs !== null && can.reviewDocuments(this.session.roles) && !["DECIDED", "CLOSED", "WITHDRAWN"].includes(this.case.status);
    return html`<div class="stack">${errorNotice(this.error)}
      ${this.docs === null ? (this.error ? nothing : html`<cds-inline-loading>Loading documents</cds-inline-loading>`) : html`<div class="doc-layout">
        <div class="stack">
          ${canUpload ? html`<div class="panel stack">
            ${dropdown({ label: "Document type", value: this.type, select: (v) => { this.type = v; }, options: TYPES.map((t) => [t, humanise(t)]) })}
            <cds-file-uploader label-title="Upload document" label-description="PDF, JPG or PNG, up to 5 MB. Upload only a masked Aadhaar; the full number must not be stored.">
              <cds-file-uploader-button size="sm" button-kind="tertiary" accept=${ACCEPT} name="document" ?disabled=${this.busy}
                @cds-file-uploader-button-changed=${this.upload}>${this.busy ? "Uploading" : "Choose file"}</cds-file-uploader-button>
            </cds-file-uploader></div>` : nothing}
          <nav class="doc-list" aria-label="Documents">${this.docs.map((x) => html`<button type="button" aria-current=${x.id === this.current ? "true" : "false"} @click=${() => { this.current = x.id; this.zoom = 100; }}>
            <span>${humanise(x.type)}</span><span>${x.name}</span>${statusTag(x.status)}<span>${dateTime(x.uploadedAt)}</span></button>`)}</nav>
        </div>
        ${d ? this.viewer(d) : html`<p class="empty">No documents yet.</p>`}</div>`}</div>`;
  }
}
