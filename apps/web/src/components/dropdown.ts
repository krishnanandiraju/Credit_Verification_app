import { html, type LitElement } from "lit";
import { ref } from "lit/directives/ref.js";

// Carbon cuts the list at five and a half rows. Show ten before it scrolls.
const taller = new CSSStyleSheet();
taller.replaceSync(".cds--list-box__menu.cds--list-box__menu { max-block-size: 20rem !important; }");
const showMore = (el?: Element) => {
  if (el) void (el as LitElement).updateComplete.then(() => {
    const root = el.shadowRoot!;
    if (!root.adoptedStyleSheets.includes(taller)) root.adoptedStyleSheets = [...root.adoptedStyleSheets, taller];
  });
};

/** Carbon's own styled menu. The browser's native list (cds-select) looks different on every computer, so it is not used. */
export function dropdown(o: { label: string; value: string; options: [string, string][]; select: (value: string) => void; hideLabel?: boolean; up?: boolean }) {
  return html`<cds-dropdown ${ref(showMore)} size="sm" title-text=${o.label} ?hide-label=${o.hideLabel ?? false} aria-label=${o.label} direction=${o.up ? "top" : "bottom"} .value=${o.value}
    @cds-dropdown-selected=${(e: CustomEvent) => o.select(e.detail.item.value)}>
    ${o.options.map(([value, text]) => html`<cds-dropdown-item value=${value}>${text}</cds-dropdown-item>`)}</cds-dropdown>`;
}
