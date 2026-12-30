import { accessToken, signIn } from "../auth";
import { maskTail } from "../format";
import {
  type Api, ApiError, type Approval, type AuditVerification, type CaseDetail, type CheckResult, type DecisionInput,
  EndpointMissing, type MaskedApplicant, type Recommendation, type RevealField,
} from "./types";

interface RawApplicant {
  id: string; fullName: string; dateOfBirth: string | null; gender: string | null; pan: string | null;
  mobile: string | null; address: string | null; aadhaarLast4: string | null;
}

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const token = await accessToken();
  const r = await fetch("/api/v1" + path, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body === undefined ? {} : { "Content-Type": "application/json" }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (r.status === 401) {
    await signIn();
    throw new ApiError("UNAUTHENTICATED", "Your session ended. Sign in again.");
  }
  const text = await r.text();
  let data: { code?: string; detail?: string } | null = null;
  try { data = text ? JSON.parse(text) : null; } catch { /* a proxy error page, not JSON */ }
  if (!r.ok) throw new ApiError(data?.code ?? `HTTP_${r.status}`, data?.detail ?? "The server could not complete the request.");
  return data as T;
}
const id = encodeURIComponent;
const missing = (endpoint: string) => async (): Promise<never> => { throw new EndpointMissing(endpoint); };

/** Talks to services/api. Methods without an endpoint fail loudly; they never return made-up data. */
export const liveApi: Api = {
  listCases: missing("GET /api/v1/cases"),
  assignToMe: missing("POST /api/v1/cases/{id}/assignee"),
  getCase: (caseId) => call<CaseDetail>("GET", `/cases/${id(caseId)}`),

  async getApplicant(applicantId): Promise<MaskedApplicant> {
    // The API returns full values, so mask here and drop the originals. Server-side masking is a listed gap.
    const a = await call<RawApplicant>("GET", `/applicants/${id(applicantId)}?reason=CASE_REVIEW`);
    return {
      id: a.id, fullName: a.fullName, dateOfBirth: a.dateOfBirth, gender: a.gender, address: a.address,
      aadhaarLast4: a.aadhaarLast4, panMasked: maskTail(a.pan), mobileMasked: maskTail(a.mobile),
    };
  },
  async reveal(applicantId, field: RevealField) {
    if (field === "account") throw new EndpointMissing("an applicant bank account number");
    const a = await call<RawApplicant>("GET", `/applicants/${id(applicantId)}?reason=REVEAL_${field.toUpperCase()}`);
    return a[field] ?? "";
  },

  runCheck: (caseId, checkId) => call("POST", `/cases/${id(caseId)}/checks/${id(checkId)}/run`),
  checkResult: (caseId, checkId) => call<CheckResult>("GET", `/cases/${id(caseId)}/checks/${id(checkId)}/result`),
  recommendation: (caseId) => call<Recommendation>("GET", `/cases/${id(caseId)}/recommendation`),
  async proposeDecision(caseId, d: DecisionInput) { await call("POST", `/cases/${id(caseId)}/decision`, d); },

  listApprovals: () => call<Approval[]>("GET", "/approvals?status=PENDING"),
  async decideApproval(approvalId, approve, reason) {
    await call("POST", `/approvals/${id(approvalId)}/${approve ? "approve" : "reject"}`, { note: reason });
    // On main an expired request still answers 200/DONE (fixed in PR #5), so check before reporting success.
    const expired = await call<Approval[]>("GET", "/approvals?status=EXPIRED");
    if (expired.some((a) => a.id === approvalId)) throw new ApiError("APPROVAL_EXPIRED", "This request had expired. Nothing was approved or rejected.");
  },

  listDocuments: missing("GET /api/v1/cases/{id}/documents"),
  uploadDocument: missing("POST /api/v1/cases/{id}/documents"),
  reviewDocument: missing("POST /api/v1/documents/{id}/review"),
  listVerifications: missing("GET /api/v1/verifications"),
  completeVerification: missing("POST /api/v1/verifications/{id}/complete"),
  listAudit: missing("GET /api/v1/audit/events"),
  verifyAudit: () => call<AuditVerification>("GET", "/audit/verify"),
};
