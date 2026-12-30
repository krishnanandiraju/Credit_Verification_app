export type CaseStatus = "AWAITING_CONSENT" | "IN_PROGRESS" | "READY_FOR_DECISION" | "PENDING_APPROVAL" | "DECIDED" | "CLOSED" | "WITHDRAWN";
export type Outcome = "APPROVE" | "REFER" | "REJECT";

export interface Session { userId: string; username: string; roles: string[] }

/** One row of the queue. No endpoint returns this yet; see docs/ui/carbon-screens.md. */
export interface CaseSummary {
  id: string;
  reference: string;
  applicantName: string;
  product: string;
  amount: number | null;
  branch: string;
  assignedTo: string | null;
  status: CaseStatus;
  updatedAt: string;
  /** Field, desk and credit checks finished, and how many came back adverse. */
  progress?: { done: number; total: number; adverse: number };
}

export interface Check {
  id: string;
  kind: "BUREAU" | "KYC" | "AADHAAR" | "ACCOUNT_AGGREGATOR";
  provider: string;
  purpose: string;
  mandatory: boolean;
  status: "PENDING" | "REQUESTED" | "SUCCEEDED" | "FAILED_RETRYABLE" | "FAILED_FINAL" | "OUTCOME_UNKNOWN" | "CANCELLED";
  attempts: number;
  lastErrorClass: string | null;
  lastErrorMessage: string | null;
  vendorRef: string | null;
  completedAt: string | null;
}

export interface CaseDetail {
  id: string;
  applicantId: string;
  product: string;
  status: CaseStatus;
  createdAt: string;
  checks: Check[];
  /** Not in the API yet. */
  reference?: string;
  amount?: number | null;
  branch?: string;
  details?: [string, string][];
}

/** Work done by people: visits, calls, desk checks, advocates and valuers. Follows the design in docs PR #3; no endpoint yet. */
export type VerificationStatus = "REQUESTED" | "ALLOCATED" | "SUBMITTED" | "COMPLETED" | "CANCELLED";
export type VerificationOutcome = "POSITIVE" | "NEGATIVE" | "REFER" | "UNABLE_TO_VERIFY";
export interface Finding { item: string; application: string; report: string; match: boolean }
export interface Verification {
  id: string;
  caseId: string;
  reference: string;
  applicantName: string;
  product: string;
  type: string;
  label: string;
  mode: string;
  assignee: string;
  dueAt: string;
  status: VerificationStatus;
  /** Null until the report arrives. */
  findings: Finding[] | null;
  outcome: VerificationOutcome | null;
  reason: string | null;
  completedBy: string | null;
  completedAt: string | null;
}

/** Applicant with identifiers already masked. Full values never enter component state until revealed. */
export interface MaskedApplicant {
  id: string;
  fullName: string;
  dateOfBirth: string | null;
  gender: string | null;
  address: string | null;
  aadhaarLast4: string | null;
  panMasked: string;
  mobileMasked: string;
  /** Not in the API yet. */
  accountMasked?: string;
}
export type RevealField = "pan" | "mobile" | "account";

export interface BureauAccount {
  lenderType: string; productType: string; sanctioned: number; currentBalance: number; overdue: number;
  opened: string; open: boolean; dpd36: (number | null)[];
}
export interface BureauResult { score: number | null; scoreVersion: string; thinFile: boolean; accounts: BureauAccount[]; alerts: string[] }
export interface KycResult { valid: boolean; nameMatchScore: number; status: string }
export type CheckResult = BureauResult | KycResult | Record<string, unknown>;

export interface Recommendation { outcome: Outcome; reasons: string[] }
export interface DecisionInput { outcome: Outcome; reasonCodes: string[]; notes: string }

export interface Approval {
  id: string;
  type: string;
  targetId: string;
  status: string;
  maker: string;
  madeAt: string;
  expiresAt: string;
  payload: Record<string, unknown>;
}

export type DocumentStatus = "PENDING" | "VERIFIED" | "REJECTED" | "NEEDS_INFO";
export interface CaseDocument {
  id: string;
  name: string;
  type: string;
  mime: string;
  url: string;
  /** Made-up page used instead of a file in the sample data. */
  sample?: { title: string; note: string; lines: string[]; mark: string };
  uploadedBy: string;
  uploadedAt: string;
  status: DocumentStatus;
  reviewReason: string | null;
}

export interface AuditEntry {
  seq: number;
  at: string;
  actor: string;
  action: string;
  target: string;
  before: string | null;
  after: string | null;
  reason: string | null;
}
export interface AuditVerification { intact: boolean; events: number; firstBrokenSeq: number | null; headHash: string }

export class ApiError extends Error {
  constructor(readonly code: string, message: string) { super(message); }
}
/** The screen is built but the server has no endpoint for it yet. */
export class EndpointMissing extends ApiError {
  constructor(readonly endpoint: string) { super("ENDPOINT_MISSING", `The server does not provide ${endpoint} yet.`); }
}

export interface Api {
  listCases(): Promise<CaseSummary[]>;
  assignToMe(caseIds: string[]): Promise<void>;
  getCase(id: string): Promise<CaseDetail>;
  getApplicant(id: string): Promise<MaskedApplicant>;
  /** Fetches one full value. The read is written to the audit log. */
  reveal(applicantId: string, field: RevealField): Promise<string>;
  runCheck(caseId: string, checkId: string): Promise<{ status: string; message: string | null }>;
  checkResult(caseId: string, checkId: string): Promise<CheckResult>;
  recommendation(caseId: string): Promise<Recommendation>;
  proposeDecision(caseId: string, d: DecisionInput): Promise<void>;
  listApprovals(): Promise<Approval[]>;
  decideApproval(approvalId: string, approve: boolean, reason: string): Promise<void>;
  listDocuments(caseId: string): Promise<CaseDocument[]>;
  uploadDocument(caseId: string, type: string, file: File): Promise<void>;
  reviewDocument(caseId: string, documentId: string, status: DocumentStatus, reason: string): Promise<void>;
  listVerifications(caseId?: string): Promise<Verification[]>;
  completeVerification(id: string, outcome: VerificationOutcome, reason: string): Promise<void>;
  listAudit(caseId?: string): Promise<AuditEntry[]>;
  verifyAudit(): Promise<AuditVerification>;
}
