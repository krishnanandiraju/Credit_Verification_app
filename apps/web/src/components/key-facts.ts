import { html } from "lit";

/** Carbon StructuredList used as a label/value list. */
export const keyFacts = (label: string, facts: [string, unknown][]) => html`<cds-structured-list condensed flush aria-label=${label}>
  <cds-structured-list-body>${facts.map(([k, v]) => html`<cds-structured-list-row>
    <cds-structured-list-cell>${k}</cds-structured-list-cell><cds-structured-list-cell>${v}</cds-structured-list-cell>
  </cds-structured-list-row>`)}</cds-structured-list-body>
</cds-structured-list>`;
