import { html } from "lit";
import type { CaseStatus } from "../api";

const STAGES = ["Application", "Consent", "Verification checks", "Officer decision", "Sanction", "Decided"];
const AT: Record<CaseStatus, number> = { AWAITING_CONSENT: 1, IN_PROGRESS: 2, READY_FOR_DECISION: 3, PENDING_APPROVAL: 4, DECIDED: 6, CLOSED: 6, WITHDRAWN: 1 };

export function loanStages(status: CaseStatus) {
  const current = AT[status];
  return html`<div class="panel stages" role="group" aria-label="Loan stages" tabindex="0"><cds-progress-indicator space-equally>
    ${STAGES.map((label, i) => {
      const stopped = status === "WITHDRAWN" && i === current;
      const state = stopped ? "invalid" : i < current ? "complete" : i === current ? "current" : "incomplete";
      const words = { invalid: "Withdrawn", complete: "Done", current: "Current stage", incomplete: "Not started" }[state];
      return html`<cds-progress-step label=${label} secondary-label=${words} icon-label=${words} state=${state} aria-current=${state === "current" ? "step" : "false"}></cds-progress-step>`;
    })}
  </cds-progress-indicator></div>`;
}
