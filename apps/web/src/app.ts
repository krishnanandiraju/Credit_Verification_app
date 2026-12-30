import Asleep20 from "@carbon/icons/es/asleep/20.js";
import Light20 from "@carbon/icons/es/light/20.js";
import Logout20 from "@carbon/icons/es/logout/20.js";
import { html, LitElement, nothing } from "lit";
import { customElement, state } from "lit/decorators.js";
import { keyed } from "lit/directives/keyed.js";
import { DEMO, demoControls, type Session, start } from "./api";
import { signIn, signOut } from "./auth";
import { icon } from "./carbon";
import { can, roleLabel } from "./permissions";
import { recall, remember } from "./storage";
import { TABS, type TabName } from "./views/case";

type Theme = "g10" | "g100";
interface Toast { id: number; title: string; subtitle: string }
const PAGES = [
  { path: "queue", label: "Application queue", allowed: can.readCases },
  { path: "verifications", label: "Field and desk checks", allowed: can.readCases },
  { path: "approvals", label: "Approvals", allowed: can.viewApprovals },
  { path: "audit", label: "Audit trail", allowed: can.viewAuditLog },
];

@customElement("cvp-app")
export class App extends LitElement {
  @state() private session: Session | null = null;
  @state() private started = false;
  @state() private failure = "";
  @state() private route = location.hash;
  @state() private theme: Theme = recall("theme") === "g100" ? "g100" : "g10";
  /** Goes up when the sample data is reset, so open screens load it again. */
  @state() private run = 0;
  @state() private toasts: Toast[] = [];
  private nextToast = 1;

  protected override createRenderRoot() { return this; }

  override connectedCallback() {
    super.connectedCallback();
    document.documentElement.dataset.theme = this.theme;
    window.addEventListener("hashchange", () => void this.navigated());
    document.addEventListener("cvp-toast", (e) => {
      this.toasts = [...this.toasts, { id: this.nextToast++, ...(e as CustomEvent).detail }];
    });
    void this.begin();
  }
  private async begin() {
    try { this.session = await start(); } catch (e) { this.failure = (e as Error).message; }
    this.started = true;
  }
  private async navigated() {
    const page = (h: string) => h.split("/").slice(0, 3).join("/");
    const moved = page(this.route) !== page(location.hash);
    this.route = location.hash;
    if (!moved) return; // a tab change keeps focus on the tab
    await this.updateComplete;
    this.querySelector<HTMLElement>("main h1")?.focus();
  }
  private toggleTheme() {
    this.theme = this.theme === "g10" ? "g100" : "g10";
    document.documentElement.dataset.theme = this.theme;
    remember("theme", this.theme);
  }
  private switchUser(username: string) {
    remember("demo-user", username, true);
    this.session = demoControls!.use(username);
  }
  private startOver() {
    demoControls!.reset();
    this.run += 1;
    this.switchUser("officer1");
    location.hash = "#/queue";
  }
  private guideTo(step: { user: string; hash: string }) {
    this.switchUser(step.user);
    location.hash = step.hash;
  }
  private view(s: Session) {
    const [, page = "", id = "", tab = "", item = ""] = this.route.split("/");
    const allowed = PAGES.filter((p) => p.allowed(s.roles));
    if (page === "cases" && id && can.readCases(s.roles)) {
      return keyed(id, html`<cvp-case .session=${s} caseId=${decodeURIComponent(id)} tab=${(tab in TABS ? tab : "profile") as TabName} item=${item}></cvp-case>`);
    }
    switch ((allowed.find((p) => p.path === page) ?? allowed[0])?.path) {
      case "queue": return html`<cvp-queue .session=${s}></cvp-queue>`;
      case "verifications": return html`<cvp-worklist .session=${s}></cvp-worklist>`;
      case "approvals": return html`<cvp-approvals .session=${s}></cvp-approvals>`;
      case "audit": return html`<cvp-audit .session=${s}></cvp-audit>`;
      default: return html`<h1 tabindex="-1">No access</h1><p>Your role has no screens here. Ask your bank admin.</p>`;
    }
  }
  private get activePage() { return this.route.split("/")[1] === "cases" ? "queue" : this.route.split("/")[1] || PAGES.find((p) => this.session && p.allowed(this.session.roles))?.path; }

  override render() {
    const s = this.session;
    const dark = this.theme === "g100";
    return html`<cds-header aria-label="Credit verification">
        <cds-skip-to-content href="#main" @click=${(e: Event) => { e.preventDefault(); this.querySelector<HTMLElement>("#main")?.focus(); }}></cds-skip-to-content>
        ${s ? html`<cds-header-menu-button button-label-active="Close menu" button-label-inactive="Open menu"></cds-header-menu-button>` : nothing}
        <cds-header-name href="#/queue" prefix="">Credit verification</cds-header-name>
        <div class="cds--header__global">
          ${DEMO ? html`<cds-tag type="outline" class="sample">Sample data</cds-tag>` : nothing}
          ${s ? html`<span class="who">${s.username}, ${roleLabel(s.roles)}</span>` : nothing}
          <cds-header-global-action class="theme-toggle" tooltip-alignment="right" tooltip-text=${dark ? "Use light theme" : "Use dark theme"} @click=${this.toggleTheme}>${icon(dark ? Light20 : Asleep20, { slot: "icon" })}</cds-header-global-action>
          ${s && !DEMO ? html`<cds-header-global-action tooltip-text="Sign out" tooltip-alignment="right" @click=${signOut}>${icon(Logout20, { slot: "icon" })}</cds-header-global-action>` : nothing}
        </div>
      </cds-header>
      ${s ? html`<cds-side-nav aria-label="Main" collapse-mode="responsive"><cds-side-nav-items>
        ${PAGES.filter((p) => p.allowed(s.roles)).map((p) => html`<cds-side-nav-link href="#/${p.path}" ?active=${p.path === this.activePage}>${p.label}</cds-side-nav-link>`)}
      </cds-side-nav-items></cds-side-nav>` : nothing}
      <div class="shell"><main id="main" class="page" tabindex="-1">
        ${demoControls && s ? html`<cvp-demo-guide @cvp-guide-step=${(e: CustomEvent) => this.guideTo(e.detail)} @cvp-guide-reset=${this.startOver}></cvp-demo-guide><div class="filters demo-user"><cds-select size="sm" label-text="View sample data as" .value=${s.username} @cds-select-selected=${(e: CustomEvent) => this.switchUser(e.detail.value)}>
          ${demoControls.users.map((u) => html`<cds-select-item value=${u.username}>${u.username}, ${roleLabel([u.role])}</cds-select-item>`)}</cds-select></div>` : nothing}
        ${!this.started ? html`<cds-inline-loading>Starting</cds-inline-loading>` : s ? keyed(`${s.userId}${this.run}`, this.view(s)) : html`<h1 tabindex="-1">Sign in</h1>
          <p class="sub">Use your bank staff account.</p>${this.failure ? html`<cds-inline-notification kind="error" low-contrast open hide-close-button title="Sign-in failed." subtitle=${this.failure}></cds-inline-notification>` : nothing}
          <cds-button @click=${() => signIn()}>Sign in</cds-button>`}
      </main></div>
      <cvp-reason-modal></cvp-reason-modal>
      <div class="toasts" role="region" aria-label="Notifications" aria-live="polite">${this.toasts.map((t) => html`<cds-toast-notification kind="success" low-contrast open timeout="8000" title=${t.title} subtitle=${t.subtitle}
        @cds-notification-closed=${() => { this.toasts = this.toasts.filter((x) => x.id !== t.id); }}></cds-toast-notification>`)}</div>`;
  }
}
