import { api, ApiError, type Approval, type CaseDetail, type Outcome, type Recommendation } from "./api";
import { toast } from "./components/notice";
import { askReason } from "./components/reason-modal";
import { humanise, inr } from "./format";

const OVERRIDE_CODES = ["ADDITIONAL_SECURITY", "GUARANTOR_ADDED", "INCOME_REASSESSED", "BUREAU_DISPUTE_RESOLVED", "ADVERSE_FIELD_INFORMATION", "POLICY_EXCEPTION", "OTHER"];
const VERB: Record<Outcome, string> = { APPROVE: "Approve loan", REFER: "Refer loan", REJECT: "Reject loan" };

/** Officer (maker) records a decision. Differing from the recommendation is an override and needs a reason code. */
export function askDecision(c: CaseDetail, rec: Recommendation, outcome: Outcome, done: () => void): void {
  const override = outcome !== rec.outcome;
  askReason({
    label: c.reference ?? `Case ${c.id}`,
    heading: override ? `${VERB[outcome]}: override the recommendation?` : `${VERB[outcome]}?`,
    consequence: `${override ? `The recommendation is ${humanise(rec.outcome)}. ` : ""}Your decision goes to a sanction authority. It takes effect only when they approve it.`,
    confirm: "Submit decision",
    danger: outcome === "REJECT",
    codes: override ? OVERRIDE_CODES : undefined,
    maxLength: 2000,
    submit: async (reason, code) => {
      await api.proposeDecision(c.id, { outcome, reasonCodes: code ? [code] : [], notes: reason });
      toast("Decision submitted", "Waiting for sanction authority approval.");
      done();
    },
  });
}

export const expired = (a: Approval) => Date.parse(a.expiresAt) <= Date.now();

export function describeApproval(a: Approval): string {
  if (a.type !== "CASE_DECISION") return `${humanise(a.type)}: ${a.targetId}`;
  const p = a.payload as { reference?: string; applicantName?: string; amount?: number; outcome: string };
  return [p.reference ?? a.targetId, p.applicantName, p.amount === undefined ? null : inr(p.amount), `proposed: ${humanise(p.outcome)}`].filter(Boolean).join(", ");
}

/** Checker approves or rejects one or more requests. Each is sent, and audited, on its own. */
export function askApproval(items: Approval[], approve: boolean, skipped: number, done: () => void): void {
  const n = items.length;
  const decisions = items.every((a) => a.type === "CASE_DECISION");
  const what = decisions ? (n === 1 ? "decision" : "decisions") : n === 1 ? "request" : "requests";
  askReason({
    label: n === 1 ? "1 request" : `${n} requests, one reason recorded on each`,
    heading: `${approve ? "Approve" : "Reject"} ${n === 1 ? "this" : `these ${n}`} ${what}?`,
    consequence: (approve
      ? "The proposed outcome below becomes final."
      : decisions ? "Nothing becomes final. Each case returns to the loan officer." : "The change is not applied.")
      + (skipped ? ` ${skipped} selected ${skipped === 1 ? "case is" : "cases are"} not waiting for your approval and will be left alone.` : ""),
    items: items.map(describeApproval),
    confirm: approve ? "Approve" : "Reject",
    danger: !approve,
    submit: async (reason) => {
      const failed: string[] = [];
      for (const a of items) {
        try {
          await api.decideApproval(a.id, approve, reason);
        } catch (e) {
          failed.push(`${describeApproval(a)}: ${e instanceof ApiError ? e.message : "failed"}`);
        }
      }
      done();
      if (failed.length) throw new ApiError(n === 1 ? "NOT_SAVED" : "SOME_NOT_SAVED", `${n - failed.length} of ${n} saved. Not saved: ${failed.join("; ")}`);
      toast(approve ? "Approved" : "Rejected", n === 1 ? describeApproval(items[0]!) : `${n} requests saved.`);
    },
  });
}
