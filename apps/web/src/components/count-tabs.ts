import { html } from "lit";

/** Filter shown as counts, so the size of each pile of work is visible before choosing it. */
export const countTabs = (label: string, items: [key: string, text: string, count: number][], active: string, select: (key: string) => void) =>
  html`<div class="counts" role="group" aria-label=${label}>${items.map(([key, text, n]) => html`<button type="button" aria-pressed=${key === active ? "true" : "false"}
    @click=${() => select(key)}><span class="count">${n}</span> <span>${text}</span></button>`)}</div>`;
