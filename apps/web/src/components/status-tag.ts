import { html } from "lit";
import { humanise } from "../format";

/** Colour is a second cue only; the words always carry the status. */
const TYPE: Record<string, string> = {
  AWAITING_CONSENT: "gray", IN_PROGRESS: "blue", READY_FOR_DECISION: "cyan", PENDING_APPROVAL: "purple", DECIDED: "green", CLOSED: "cool-gray", WITHDRAWN: "warm-gray",
  PENDING: "gray", REQUESTED: "blue", SUCCEEDED: "green", FAILED_RETRYABLE: "magenta", FAILED_FINAL: "red", OUTCOME_UNKNOWN: "magenta", CANCELLED: "warm-gray",
  ALLOCATED: "blue", SUBMITTED: "cyan", COMPLETED: "green", POSITIVE: "green", NEGATIVE: "red", UNABLE_TO_VERIFY: "magenta",
  VERIFIED: "green", REJECTED: "red", NEEDS_INFO: "purple", APPROVE: "green", REFER: "purple", REJECT: "red",
};
export const statusTag = (code: string) => html`<cds-tag size="sm" type=${TYPE[code] ?? "gray"}>${humanise(code)}</cds-tag>`;
