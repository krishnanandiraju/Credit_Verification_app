import { html, LitElement, nothing } from "lit";
import { customElement, query, state } from "lit/decorators.js";
import { containsIdentifier, humanise } from "../format";
import { errorNotice } from "./notice";

export interface ReasonRequest {
  heading: string;
  label: string;
  /** What will happen, in plain words. */
  consequence: string;
  items?: string[];
  confirm: string;
  danger?: boolean;
  /** Reason codes to choose from; when given, one is required. */
  codes?: string[];
  /** The API stores at most this many characters. */
  maxLength?: number;
  submit: (reason: string, code: string | null) => Promise<void>;
}

/** One confirmation dialog for every approve, reject, override and review. It cannot be confirmed without a reason. */
@customElement("cvp-reason-modal")
export class ReasonModal extends LitElement {
  @state() private request: ReasonRequest | null = null;
  @state() private open = false;
  @state() private reason = "";
  @state() private code = "";
  @state() private checked = false;
  @state() private busy = false;
  @state() private error: unknown = null;
  @query("cds-textarea") private field!: HTMLElement;

  protected override createRenderRoot() { return this; }

  async ask(request: ReasonRequest) {
    Object.assign(this, { request, reason: "", code: "", checked: false, busy: false, error: null });
    await this.updateComplete;
    this.open = true;
  }
  private get reasonProblem(): string {
    if (this.reason.trim().length < 5) return "Enter a reason of at least 5 characters.";
    if (containsIdentifier(this.reason)) return "Remove PAN, Aadhaar, account or phone numbers from the reason.";
    return "";
  }
  private async confirm() {
    const r = this.request!;
    this.checked = true;
    if (this.reasonProblem || (r.codes && !this.code)) {
      this.field.focus();
      return;
    }
    this.busy = true;
    this.error = null;
    try {
      await r.submit(this.reason.trim(), this.code || null);
      this.open = false;
    } catch (e) {
      this.error = e;
    } finally {
      this.busy = false;
    }
  }

  override render() {
    const r = this.request;
    const problem = this.checked ? this.reasonProblem : "";
    return html`<cds-modal size="sm" ?open=${this.open} prevent-close-on-click-outside
      @cds-modal-beingclosed=${(e: Event) => { if (this.busy) e.preventDefault(); }} @cds-modal-closed=${() => { this.open = false; }}>
      ${r ? html`<cds-modal-header>
        <cds-modal-close-button close-button-label="Close"></cds-modal-close-button>
        <cds-modal-label>${r.label}</cds-modal-label>
        <cds-modal-heading>${r.heading}</cds-modal-heading>
      </cds-modal-header>
      <cds-modal-body><div class="modal-fields">
        <p>${r.consequence}</p>
        ${r.items ? html`<ul class="modal-list">${r.items.map((i) => html`<li>${i}</li>`)}</ul>` : nothing}
        ${r.codes ? html`<cds-select label-text="Reason code (required)" .value=${this.code || "NONE"} ?invalid=${this.checked && !this.code} invalid-text="Choose a reason code."
          @cds-select-selected=${(e: CustomEvent) => { this.code = e.detail.value === "NONE" ? "" : e.detail.value; }}>
          <cds-select-item value="NONE">Choose a reason code</cds-select-item>
          ${r.codes.map((c) => html`<cds-select-item value=${c}>${humanise(c)}</cds-select-item>`)}
        </cds-select>` : nothing}
        <cds-textarea data-modal-primary-focus label="Reason (required)" rows="3" max-count=${r.maxLength ?? 500} enable-counter .value=${this.reason}
          helper-text="Do not enter PAN, Aadhaar, account or phone numbers." ?invalid=${problem !== ""} invalid-text=${problem}
          @input=${(e: Event) => { this.reason = (e.target as HTMLInputElement & { value: string }).value; }}></cds-textarea>
        ${errorNotice(this.error)}
      </div></cds-modal-body>
      <cds-modal-footer>
        <cds-modal-footer-button kind="secondary" data-modal-close ?disabled=${this.busy}>Cancel</cds-modal-footer-button>
        <cds-modal-footer-button kind=${r.danger ? "danger" : "primary"} ?disabled=${this.busy} @click=${this.confirm}>${this.busy ? "Saving" : r.confirm}</cds-modal-footer-button>
      </cds-modal-footer>` : nothing}
    </cds-modal>`;
  }
}
export function askReason(request: ReasonRequest): void {
  void document.querySelector<ReasonModal>("cvp-reason-modal")!.ask(request);
}
