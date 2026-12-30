import { html, LitElement, nothing, type TemplateResult } from "lit";
import { customElement, property, state } from "lit/decorators.js";
import { repeat } from "lit/directives/repeat.js";

export interface Column<T> {
  key: string;
  label: string;
  /** Value used for sorting and search. */
  value: (row: T) => string | number | null;
  render?: (row: T) => unknown;
  numeric?: boolean;
  wrap?: boolean;
}
const PAGE_SIZE = 20;
type Direction = "none" | "ascending" | "descending";

/**
 * Carbon DataTable with paging. Carbon's own table sorts and filters by moving DOM nodes, which only sees the
 * current page, so this element handles the header, search and selection events itself and re-renders the rows.
 */
@customElement("cvp-data-table")
export class CvpDataTable<T = unknown> extends LitElement {
  @property({ attribute: false }) columns: Column<T>[] = [];
  @property({ attribute: false }) rows: T[] = [];
  @property({ attribute: false }) rowId: (row: T) => string = () => "";
  @property({ attribute: false }) rowLabel: (row: T) => string = () => "row";
  @property({ attribute: false }) selected: Set<string> = new Set();
  /** Buttons shown while rows are selected. Leave out for a read-only table. */
  @property({ attribute: false }) batchActions: TemplateResult | null = null;
  /** Filters shown beside the search box. */
  @property({ attribute: false }) tools: TemplateResult | null = null;
  /** Where a click anywhere on a row goes. The row still needs a link for keyboard users. */
  @property({ attribute: false }) rowHref: ((row: T) => string) | null = null;
  @property() label = "";
  @property() searchLabel = "Search";
  /** Short fixed lists: no search and no paging. */
  @property({ type: Boolean }) compact = false;
  @property() emptyText = "Nothing to show.";
  @state() private search = "";
  @state() private sortKey = "";
  @state() private direction: Direction = "none";
  @state() private page = 1;

  protected override createRenderRoot() { return this; }

  override willUpdate(changed: Map<string, unknown>) {
    if (changed.has("rows")) this.page = Math.min(this.page, Math.max(1, Math.ceil(this.rows.length / PAGE_SIZE)));
  }

  private get matching(): T[] {
    const words = this.search.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const out = this.rows.filter((r) => {
      const text = this.columns.map((c) => c.value(r) ?? "").join(" ").toLowerCase();
      return words.every((w) => text.includes(w));
    });
    const col = this.columns.find((c) => c.key === this.sortKey);
    if (!col || this.direction === "none") return out;
    const sign = this.direction === "ascending" ? 1 : -1;
    return out.sort((a, b) => {
      const x = col.value(a);
      const y = col.value(b);
      if (x === null || y === null) return x === y ? 0 : x === null ? 1 : -1; // blanks last either way
      return sign * (typeof x === "number" && typeof y === "number" ? x - y : String(x).localeCompare(String(y), "en-IN", { numeric: true }));
    });
  }
  private select(next: Set<string>) {
    this.selected = next;
    this.dispatchEvent(new CustomEvent("cvp-selection", { detail: next }));
  }
  private onSort(e: CustomEvent) {
    e.preventDefault();
    e.stopPropagation();
    this.sortKey = (e.target as HTMLElement).dataset.key!;
    this.direction = e.detail.sortDirection;
  }
  private open(e: Event, row: T) {
    const inner = (e.composedPath() as Element[]).some((n) => ["CDS-CHECKBOX", "CDS-LINK", "CDS-BUTTON", "INPUT", "LABEL"].includes(n.tagName));
    if (this.rowHref && !inner && !getSelection()?.toString()) location.hash = this.rowHref(row);
  }
  private onRow(e: CustomEvent) {
    e.stopPropagation();
    const next = new Set(this.selected);
    const key = (e.target as HTMLElement).dataset.id!;
    if (e.detail.selected) next.add(key); else next.delete(key);
    this.select(next);
  }
  private onAll(e: CustomEvent, visible: T[]) {
    e.stopPropagation();
    const next = new Set(this.selected);
    for (const r of visible) if (e.detail.selected) next.add(this.rowId(r)); else next.delete(this.rowId(r));
    this.select(next);
  }

  /** Two fixes inside Carbon's shadow roots: its search input has role="search", and its checkbox cell has no role. */
  override updated() {
    const search = this.querySelector<LitElement>("cds-table-toolbar-search");
    void search?.updateComplete.then(() => search.shadowRoot?.querySelector("input")?.setAttribute("role", "searchbox"));
    if (!this.batchActions) return;
    for (const row of this.querySelectorAll<LitElement>("cds-table-row, cds-table-header-row")) {
      void row.updateComplete.then(() => row.shadowRoot?.querySelector(".cds--table-column-checkbox")
        ?.setAttribute("role", row.localName === "cds-table-row" ? "cell" : "columnheader"));
    }
  }

  override render() {
    const all = this.matching;
    const page = Math.min(this.page, Math.max(1, Math.ceil(all.length / PAGE_SIZE)));
    const visible = all.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);
    const selectable = this.batchActions !== null;
    const count = this.selected.size;
    // The toolbar sits beside the table, not in its slot: search and buttons are not valid children of role="table".
    return html`${this.compact ? nothing : html`<cds-table-toolbar size="sm">
          ${selectable ? html`<cds-table-batch-actions size="sm" .active=${count > 0} .selectedRowsCount=${count} ?inert=${count === 0}
            @cds-table-batch-actions-cancel-clicked=${(e: Event) => { e.stopPropagation(); this.select(new Set()); }}>
            ${this.batchActions}
          </cds-table-batch-actions>` : nothing}
          <cds-table-toolbar-content .hasBatchActions=${count > 0} ?inert=${count > 0}>
            <cds-table-toolbar-search persistent close-button-label-text="Clear search" size="sm" label-text=${this.searchLabel} placeholder=${this.searchLabel}
              @cds-search-input=${(e: CustomEvent) => { e.stopPropagation(); this.search = e.detail.value ?? ""; this.page = 1; }}></cds-table-toolbar-search>${this.tools}
          </cds-table-toolbar-content>
        </cds-table-toolbar>`}
      <div class="table-scroll">
      <cds-table size="sm" aria-label=${this.label}>
        <cds-table-head @cds-table-header-cell-sort=${this.onSort}>
          <cds-table-header-row selection-name=${selectable ? "all" : ""} selection-label="Select all rows on this page"
            .selected=${visible.length > 0 && visible.every((r) => this.selected.has(this.rowId(r)))}
            @cds-table-change-selection-all=${(e: CustomEvent) => this.onAll(e, visible)}>
            ${this.columns.map((c) => {
              const dir = c.key === this.sortKey ? this.direction : "none";
              return html`<cds-table-header-cell is-sortable data-key=${c.key} .sortDirection=${dir} ?sort-active=${dir !== "none"}
                aria-sort=${dir} class=${c.numeric ? "num" : ""}>${c.label}</cds-table-header-cell>`;
            })}
          </cds-table-header-row>
        </cds-table-head>
        <cds-table-body @cds-table-row-change-selection=${this.onRow}>
          ${repeat(visible, this.rowId, (r) => html`<cds-table-row size="md" class=${this.rowHref ? "opens" : ""} @click=${(e: Event) => this.open(e, r)} data-id=${this.rowId(r)} selection-name=${selectable ? this.rowId(r) : ""}
            selection-label=${`Select ${this.rowLabel(r)}`} .selected=${this.selected.has(this.rowId(r))}>
            ${this.columns.map((c) => html`<cds-table-cell class=${[c.numeric ? "num" : "", c.wrap ? "wrap" : "nowrap"].join(" ")}>${c.render ? c.render(r) : c.value(r) ?? "—"}</cds-table-cell>`)}
          </cds-table-row>`)}
        </cds-table-body>
      </cds-table></div>
      ${visible.length ? nothing : html`<p class="empty">${this.search ? "No rows match your search." : this.emptyText}</p>`}
      <p class="vh" role="status">${all.length} rows</p>
      ${all.length > PAGE_SIZE ? html`<div class="pager"><span>${(page - 1) * PAGE_SIZE + 1}–${Math.min(page * PAGE_SIZE, all.length)} of ${all.length}</span>
        <cds-button size="sm" kind="ghost" ?disabled=${page === 1} @click=${() => { this.page = page - 1; }}>Previous page</cds-button>
        <cds-button size="sm" kind="ghost" ?disabled=${page * PAGE_SIZE >= all.length} @click=${() => { this.page = page + 1; }}>Next page</cds-button></div>` : nothing}`;
  }
}
