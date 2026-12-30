# ADR-0010: IBM Carbon Web Components for the bank staff screens

Status: **Accepted** (2026-12-30). Number 0010 leaves room for ADRs in open pull requests.

**Context.** `main` had no frontend, only an API and a clickable prototype. The bank staff app must look solid, dense and trustworthy. The product owner chose IBM Carbon, with this rule: React if a React frontend exists, otherwise Carbon Web Components.

**Decision.** `apps/web` uses `@carbon/web-components` with `@carbon/styles`, on Lit, TypeScript and Vite. Themes are g10 (default) and g100. The font is IBM Plex Sans, served from our own build.

**Consequences.**
- Replaces the React + Radix + Tailwind proposal in `architecture/01-tech-stack.md`. No React code existed, so nothing is thrown away.
- Per-bank branding is limited to Carbon theme tokens.
- Carbon's table sorts and filters only the rows on the page, so `cvp-data-table` does sorting, search and selection over the whole list itself.
- Three small accessibility gaps inside Carbon's shadow roots are patched from outside (search role, checkbox cell role, file input name). Recheck them on each Carbon upgrade; the axe tests fail if a patch stops working.
- Carbon keeps its own short state transitions (for example, opening a dialog). The app adds no animation.
