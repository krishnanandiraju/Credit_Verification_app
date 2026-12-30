import { html, LitElement, nothing } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { api, type RevealField } from "../api";
import { errorNotice } from "./notice";

const HIDE_AFTER_MS = 30_000;

/** A masked identifier. Permitted roles can fetch the full value; the API audits that read. It hides again by itself. */
@customElement("cvp-masked")
export class MaskedValue extends LitElement {
  @property() masked = "";
  @property() name = "";
  @property() applicant = "";
  @property() field: RevealField = "pan";
  @property({ type: Boolean }) allowed = false;
  @state() private full: string | null = null;
  @state() private error: unknown = null;
  private timer = 0;
  private readonly onHide = () => { if (document.hidden) this.hide(); };

  protected override createRenderRoot() { return this; }
  override connectedCallback() { super.connectedCallback(); document.addEventListener("visibilitychange", this.onHide); }
  override disconnectedCallback() { super.disconnectedCallback(); document.removeEventListener("visibilitychange", this.onHide); this.hide(); }
  override willUpdate(c: Map<string, unknown>) { if (c.has("applicant") || c.has("field")) this.hide(); }

  private hide() { clearTimeout(this.timer); this.full = null; }
  private async toggle() {
    if (this.full !== null) return this.hide();
    this.error = null;
    const asked = this.applicant + this.field;
    try {
      const value = await api.reveal(this.applicant, this.field);
      if (asked !== this.applicant + this.field || !this.isConnected) return;
      this.full = value;
      this.timer = window.setTimeout(() => this.hide(), HIDE_AFTER_MS);
    } catch (e) {
      this.error = e;
    }
  }
  override render() {
    const shown = this.full !== null;
    return html`<span class="masked"><span class="mono" aria-live="polite">${this.full ?? this.masked}</span>
      ${this.allowed ? html`<cds-button kind="ghost" size="xs" @click=${this.toggle}>${shown ? "Hide" : "Reveal"}<span class="vh"> ${this.name}</span></cds-button>` : nothing}
    </span>${errorNotice(this.error)}`;
  }
}
