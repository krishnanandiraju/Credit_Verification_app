import { maskTail } from "../format";
import { CHECKS_FOR, findingsFor, KINDS, STORIES, type Story, type VerificationKind } from "./demo-cases";
import type { Role } from "../permissions";
import {
  type Api, ApiError, type Approval, type AuditEntry, type BureauResult, type CaseDetail, type CaseDocument, type CaseStatus,
  type CaseSummary, type Check, type CheckResult, type DocumentStatus, type Outcome, type Recommendation, type Session, type Verification,
} from "./types";

/**
 * In-browser sample data for `npm run demo` and the UI tests. Every person, number and document is invented.
 * It copies the API's rules (maker is not checker, state checks, override reasons) so the screens behave the same.
 * Loaded only when Vite runs in "demo" mode; a normal build leaves this file out.
 */
export const DEMO_USERS: { username: string; role: Role }[] = [
  { username: "officer1", role: "credit_officer" },
  { username: "verifier1", role: "verification_ops" },
  { username: "sanction1", role: "sanction_authority" },
  { username: "auditor1", role: "auditor" },
  { username: "admin1", role: "bank_admin" },
];
let me: Session = { userId: "officer1", username: "officer1", roles: ["credit_officer"] };
export function useDemoUser(username: string): Session {
  const u = DEMO_USERS.find((x) => x.username === username) ?? DEMO_USERS[0]!;
  me = { userId: u.username, username: u.username, roles: [u.role] };
  return me;
}

interface Person { id: string; fullName: string; dateOfBirth: string; gender: string; pan: string; mobile: string; address: string; aadhaarLast4: string; account: string }
interface DemoCase extends CaseSummary { createdAt: string; person: Person; checks: Check[]; documents: CaseDocument[]; score: number; details?: [string, string][]; story?: string }

const NAMES = ["Asha Kulkarni", "Ramesh Patil", "Fatima Shaikh", "Suresh Naidu", "Lakshmi Iyer", "Gurpreet Gill", "Meena Joshi", "Anil Deshmukh",
  "Kavita Rao", "Joseph D'Souza", "Nirmala Hegde", "Vijay Solanki", "Rekha Bhosale", "Imran Ansari", "Sunita Pawar", "Prakash Reddy"];
const PRODUCTS: [string, number][] = [["HOME_LOAN", 3450000], ["EDUCATION_LOAN", 685000], ["VEHICLE_LOAN", 925000], ["BUSINESS_LOAN", 12500000], ["PERSONAL_LOAN", 340000]];
const BRANCHES = ["Pune Main", "Kothrud", "Satara", "Kolhapur"];
const STATUSES: CaseStatus[] = ["READY_FOR_DECISION", "PENDING_APPROVAL", "IN_PROGRESS", "AWAITING_CONSENT", "PENDING_APPROVAL", "READY_FOR_DECISION", "DECIDED", "IN_PROGRESS", "WITHDRAWN"];
const T0 = Math.floor(Date.now() / 60_000) * 60_000;
const uuid = (kind: number, n: number) => `${String(kind).padStart(8, "0")}-0000-4000-8000-${String(n).padStart(12, "0")}`;
const at = (minutesAgo: number) => new Date(T0 - minutesAgo * 60_000).toISOString();

const cases: DemoCase[] = [];
const verifications: Verification[] = [];
const approvals: (Approval & { caseId?: string })[] = [];
const audit: (AuditEntry & { caseId: string | null })[] = [];

function log(actor: string, action: string, target: string, before: string | null, after: string | null, reason: string | null, caseId: string | null, when = new Date().toISOString()) {
  audit.push({ seq: audit.length + 1, at: when, actor, action, target, before, after, reason, caseId });
}

/** A drawn placeholder page, clearly marked as a specimen. */
function specimen(title: string, lines: string[]): string {
  const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 780" font-family="IBM Plex Sans, Arial, sans-serif">
<rect width="600" height="780" fill="#fff"/><rect x="24" y="24" width="552" height="732" fill="none" stroke="#8d8d8d"/>
<text x="48" y="80" font-size="26" font-weight="600" fill="#161616">${esc(title)}</text>
<text x="48" y="108" font-size="14" fill="#525252">Specimen for demonstration. Not a real document.</text>
<line x1="48" x2="552" y1="128" y2="128" stroke="#8d8d8d"/>
${lines.map((l, i) => `<text x="48" y="${172 + i * 38}" font-size="18" fill="#161616">${esc(l)}</text>`).join("")}
<text x="300" y="560" font-size="84" font-weight="600" fill="#e0e0e0" text-anchor="middle" transform="rotate(-24 300 560)">SPECIMEN</text></svg>`;
  return `data:image/svg+xml,${encodeURIComponent(svg)}`;
}

function build(n: number): DemoCase {
  const fullName = NAMES[n % NAMES.length]!;
  const [product, base] = PRODUCTS[n % PRODUCTS.length]!;
  const status = STATUSES[n % STATUSES.length]!;
  const letter = fullName.split(" ")[1]!.charAt(0).toUpperCase();
  const person: Person = {
    id: uuid(2, n), fullName, dateOfBirth: `${1962 + (n * 7) % 38}-0${1 + n % 9}-1${n % 9}`, gender: n % 2 ? "M" : "F",
    pan: `ZZZP${letter}${String(1000 + n * 37).slice(-4)}Q`, mobile: `90000${String(10000 + n * 113).slice(-5)}`,
    address: `${12 + n}, Sample Road, ${BRANCHES[n % 4]}, Maharashtra`, aadhaarLast4: String(1000 + n * 71).slice(-4),
    account: `0012${String(34560000 + n * 9173).padStart(10, "0")}`,
  };
  const done = !["AWAITING_CONSENT", "IN_PROGRESS", "WITHDRAWN"].includes(status);
  const check = (k: number, kind: Check["kind"], provider: string, purpose: string, ok: boolean, mandatory = true): Check => ({
    id: uuid(30 + k, n), kind, provider, purpose, mandatory, attempts: ok ? 1 : 0, lastErrorClass: null, lastErrorMessage: null,
    status: ok ? "SUCCEEDED" : status === "WITHDRAWN" ? "CANCELLED" : "PENDING", vendorRef: ok ? `SBX-${7000 + n}` : null, completedAt: ok ? at(n * 35 + 60) : null,
  });
  const doc = (k: number, type: string, lines: string[], reviewed: boolean): CaseDocument => ({
    id: uuid(40 + k, n), name: `${type.toLowerCase()}-${n + 1}.svg`, type, mime: "image/svg+xml", url: specimen(type.replaceAll("_", " "), lines),
    uploadedBy: "officer1", uploadedAt: at(n * 35 + 240), status: reviewed ? "VERIFIED" : "PENDING", reviewReason: reviewed ? "Matches the application" : null,
  });
  return {
    id: uuid(1, n), reference: `LN-2026-${String(1042 + n)}`, applicantName: fullName, product, amount: base + (n * 25000) % 900000,
    branch: BRANCHES[n % 4]!, assignedTo: n % 4 === 3 ? null : "officer1", status, createdAt: at(n * 35 + 300), updatedAt: at(n * 35), person,
    checks: [
      check(0, "KYC", "KYC_SANDBOX", "KYC_VERIFICATION", done || status === "IN_PROGRESS"),
      check(1, "BUREAU", "BUREAU_SANDBOX", "CREDIT_APPRAISAL", done),
      check(2, "AADHAAR", "AADHAAR_SANDBOX", "KYC_VERIFICATION", done, false),
    ],
    score: n % 5 === 0 && n > 0 ? 612 : 700 + (n * 13) % 120,
    documents: status === "AWAITING_CONSENT" ? [] : [
      doc(0, "PAN_CARD", [`Name: ${fullName}`, `PAN: ${maskTail(person.pan)}`, `Date of birth: ${person.dateOfBirth}`], done),
      doc(1, "MASKED_AADHAAR", [`Name: ${fullName}`, `Aadhaar: XXXX XXXX ${person.aadhaarLast4}`, `Address: ${person.address}`], done && n % 2 === 0),
      doc(2, "SALARY_SLIP", [`Employee: ${fullName}`, "Employer: Sample Industries", "Net pay: ₹78,450"], false),
    ],
  };
}

/** The guided applications reuse a generated one and replace what the story needs. */
const STORY_BASE = 100;
function buildStory(s: Story, i: number): DemoCase {
  const n = STORY_BASE + i;
  const base = build(n);
  const pending = s.status === "AWAITING_CONSENT";
  const minutes = 12 + i * 7;
  const person: Person = { ...base.person, fullName: s.name, gender: s.gender, dateOfBirth: s.dateOfBirth, address: s.address, pan: `ZZZP${s.name.split(" ")[1]!.charAt(0)}${2100 + i * 37}Q` };
  const doc = ([type, lines]: [string, string[]], k: number): CaseDocument => ({
    id: uuid(50 + k, n), name: `${type.toLowerCase().replaceAll("_", "-")}.svg`, type, mime: "image/svg+xml", url: specimen(type.replaceAll("_", " "), lines),
    uploadedBy: "officer1", uploadedAt: at(minutes + 2900), status: pending || s.status === "IN_PROGRESS" ? "PENDING" : "VERIFIED", reviewReason: pending || s.status === "IN_PROGRESS" ? null : "Matches the application",
  });
  return {
    ...base, reference: `LN-2026-${1101 + i}`, applicantName: s.name, product: s.product, amount: s.amount, branch: s.branch, assignedTo: "officer1", status: s.status,
    createdAt: at(minutes + 3000), updatedAt: at(minutes), person, score: s.score, details: s.details, story: s.key,
    checks: base.checks.map((k) => ({ ...k, status: pending ? "PENDING" : "SUCCEEDED", attempts: pending ? 0 : 1, vendorRef: pending ? null : `SBX-${7000 + n}`, completedAt: pending ? null : at(minutes + 2700) })),
    documents: [
      doc(["PAN_CARD", [`Name: ${s.name}`, `PAN: ${maskTail(person.pan)}`, `Date of birth: ${s.dateOfBirth}`]], 0),
      doc(["MASKED_AADHAAR", [`Name: ${s.name}`, `Aadhaar: XXXX XXXX ${person.aadhaarLast4}`, `Address: ${s.address}`]], 1),
      ...s.documents.map((d, k) => doc(d, k + 2)),
    ],
  };
}
function addVerifications(c: DemoCase, n: number, story?: Story) {
  const updated = Date.parse(c.updatedAt);
  for (const [k, kind] of (CHECKS_FOR[c.product] ?? []).entries()) {
    const result = story ? story.results[kind] : ["READY_FOR_DECISION", "PENDING_APPROVAL", "DECIDED"].includes(c.status) ? (["POSITIVE", "Report matches the application"] as const) : undefined;
    const status = result ? "COMPLETED" : c.status === "AWAITING_CONSENT" ? "REQUESTED" : c.status === "WITHDRAWN" ? "CANCELLED" : story || (n + k) % 3 === 0 ? "SUBMITTED" : "ALLOCATED";
    const received = result || status === "SUBMITTED";
    verifications.push({
      id: uuid(70 + k, n), caseId: c.id, reference: c.reference, applicantName: c.applicantName, product: c.product, type: kind, label: KINDS[kind].label, mode: KINDS[kind].mode,
      assignee: KINDS[kind].assignee, dueAt: new Date(updated + (story ? 5 + k : KINDS[kind].days * 24 - 18 + (n % 4) * 5) * 3600_000).toISOString(), status,
      findings: received ? findingsFor(kind, { name: c.applicantName, address: c.person.address, amount: c.amount!, branch: c.branch }, story) : null,
      outcome: result?.[0] ?? null, reason: result?.[1] ?? null, completedBy: result ? "verifier1" : null, completedAt: result ? new Date(updated - (120 - k * 9) * 60_000).toISOString() : null,
    });
  }
}
for (const [i, s] of STORIES.entries()) {
  const c = buildStory(s, i);
  cases.push(c);
  addVerifications(c, STORY_BASE + i, s);
}
for (let n = 0; n < 54; n++) {
  const c = build(n);
  cases.push(c);
  addVerifications(c, n);
}
for (const [i, s] of STORIES.entries()) {
  const c = cases[i]!;
  const minutes = 12 + i * 7;
  log("officer1", "CASE_OPENED", c.reference, null, "AWAITING_CONSENT", null, c.id, c.createdAt);
  if (c.status === "AWAITING_CONSENT") continue;
  log("officer1", "CONSENT_RECORDED", c.reference, null, "GRANTED", "Signed consent form received", c.id, at(minutes + 2810));
  log("officer1", "CASE_STATUS_CHANGED", c.reference, "AWAITING_CONSENT", "IN_PROGRESS", null, c.id, at(minutes + 2805));
  for (const k of c.checks) log("officer1", "CHECK_COMPLETED", c.reference, "PENDING", "SUCCEEDED", k.provider, c.id, k.completedAt!);
  for (const v of verifications.filter((x) => x.caseId === c.id && x.outcome)) log("verifier1", "VERIFICATION_COMPLETED", `${c.reference} ${v.label}`, "SUBMITTED", v.outcome, v.reason, c.id, v.completedAt!);
  if (c.status === "IN_PROGRESS") continue;
  log("officer1", "CASE_STATUS_CHANGED", c.reference, "IN_PROGRESS", "READY_FOR_DECISION", null, c.id, at(minutes + 60));
  if (!s.proposal) continue;
  propose(c, s.proposal.outcome, recommend(c).outcome, s.proposal.codes, "officer1", at(minutes + (s.proposal.sanctioned ? 40 : 0)), s.proposal.notes);
  if (!s.proposal.sanctioned) continue;
  approvals.at(-1)!.status = "APPROVED";
  log("sanction1", "APPROVAL_APPROVED", c.reference, "PENDING", "APPROVED", s.proposal.sanctioned, c.id, at(minutes));
  setStatus(c, "DECIDED", "sanction1", null, at(minutes));
}
for (const [n, c] of [...cases.slice(STORIES.length).entries()].reverse()) {
  log("officer1", "CASE_OPENED", c.reference, null, "AWAITING_CONSENT", null, c.id, c.createdAt);
  if (c.status === "AWAITING_CONSENT") continue;
  log("officer1", "CASE_STATUS_CHANGED", c.reference, "AWAITING_CONSENT", "IN_PROGRESS", null, c.id, at(n * 35 + 200));
  if (c.status === "PENDING_APPROVAL" || c.status === "READY_FOR_DECISION" || c.status === "DECIDED") {
    log("officer1", "CASE_STATUS_CHANGED", c.reference, "IN_PROGRESS", "READY_FOR_DECISION", null, c.id, at(n * 35 + 50));
  }
  if (c.status === "PENDING_APPROVAL") {
    // One request is made by the sanction user so the maker-checker refusal can be seen.
    const maker = n === 13 ? "sanction1" : "officer1";
    propose(c, "APPROVE", "APPROVE", [], maker, at(n * 35), "Income and bureau record support the amount.");
  }
}
audit.sort((a, b) => a.at.localeCompare(b.at)).forEach((e, i) => { e.seq = i + 1; });
approvals.push({
  id: uuid(5, 900), type: "PROVIDER_CONFIG_CHANGE", targetId: "BUREAU_SANDBOX", status: "PENDING", maker: "admin2", madeAt: at(90), expiresAt: at(90 - 72 * 60),
  payload: { provider: "BUREAU_SANDBOX", environment: "SANDBOX", enabled: true },
});

function propose(c: DemoCase, outcome: Outcome, recommendation: Outcome, reasonCodes: string[], maker: string, when: string, notes: string) {
  approvals.push({
    id: uuid(5, approvals.length + 1), type: "CASE_DECISION", targetId: c.id, caseId: c.id, status: "PENDING", maker, madeAt: when,
    expiresAt: new Date(Date.parse(when) + 72 * 3600_000).toISOString(),
    payload: { caseId: c.id, reference: c.reference, applicantName: c.applicantName, amount: c.amount, outcome, recommendation, reasonCodes, notes },
  });
  setStatus(c, "PENDING_APPROVAL", maker, `Proposed: ${outcome}. ${notes}`, when);
}
function setStatus(c: DemoCase, to: CaseStatus, actor: string, reason: string | null, when = new Date().toISOString()) {
  if (c.status !== to || reason) log(actor, "CASE_STATUS_CHANGED", c.reference, c.status === to ? "READY_FOR_DECISION" : c.status, to, reason, c.id, when);
  c.status = to;
  c.updatedAt = when;
}
function find(id: string): DemoCase {
  const c = cases.find((x) => x.id === id);
  if (!c) throw new ApiError("NOT_FOUND", "case not found");
  return c;
}
function need(...roles: Role[]) {
  if (!roles.some((r) => me.roles.includes(r))) throw new ApiError("FORBIDDEN", "not permitted for your role");
}
function readyIfDone(c: DemoCase) {
  const done = c.checks.every((x) => !x.mandatory || x.status === "SUCCEEDED") && verifications.every((v) => v.caseId !== c.id || v.status === "COMPLETED");
  if (c.status === "IN_PROGRESS" && done) setStatus(c, "READY_FOR_DECISION", me.username, null);
}
/** Sample data only: agency reports arrive at once, so a presenter does not have to wait days for them. */
export async function recordConsent(caseId: string): Promise<void> {
  need("credit_officer");
  const c = find(caseId);
  if (c.status !== "AWAITING_CONSENT") throw new ApiError("CONSENT_EXISTS", "consent is already recorded");
  log(me.username, "CONSENT_RECORDED", c.reference, null, "GRANTED", "Signed consent form received", c.id);
  setStatus(c, "IN_PROGRESS", me.username, null);
  const story = STORIES.find((s) => s.key === c.story);
  for (const v of verifications.filter((x) => x.caseId === caseId)) {
    v.status = "SUBMITTED";
    v.findings = findingsFor(v.type as VerificationKind, { name: c.applicantName, address: c.person.address, amount: c.amount!, branch: c.branch }, story);
  }
  for (const k of c.checks) if (k.kind === "AADHAAR") Object.assign(k, { status: "SUCCEEDED", attempts: 1, vendorRef: "SBX-NEW", completedAt: new Date().toISOString() });
}
const needReason = (reason: string) => { if (!reason.trim()) throw new ApiError("REASON_REQUIRED", "a reason is required"); };
const copy = <T>(v: T): T => structuredClone(v);

function resultOf(c: DemoCase, k: Check): CheckResult {
  if (k.kind === "BUREAU") {
    const late = c.score < 650;
    return {
      score: c.score, scoreVersion: "SANDBOX", thinFile: false, alerts: [],
      accounts: [
        { lenderType: "Bank", productType: "HOME_LOAN", sanctioned: 2500000, currentBalance: 1834500, overdue: 0, opened: "2021-04-12", open: true, dpd36: [0, 0, 0, 0, 0, 0] },
        { lenderType: "NBFC", productType: "CONSUMER_LOAN", sanctioned: 60000, currentBalance: 12000, overdue: late ? 4000 : 0, opened: "2025-08-03", open: true, dpd36: late ? [35, 5, 0, 0, 0, 0] : [0, 0, 0, 0, 0, 0] },
      ],
    } satisfies BureauResult;
  }
  if (k.kind === "KYC") return { valid: true, nameMatchScore: 96, status: "OPERATIVE" };
  return { authenticated: true };
}
function recommend(c: DemoCase): Recommendation {
  const b = resultOf(c, c.checks.find((k) => k.kind === "BUREAU")!) as BureauResult;
  if (c.checks.some((k) => k.mandatory && k.status !== "SUCCEEDED")) return { outcome: "REFER", reasons: ["CHECK_NOT_COMPLETED"] };
  const adverse = verifications.filter((v) => v.caseId === c.id && v.outcome && v.outcome !== "POSITIVE");
  if (adverse.length) {
    // A sample rule. The real recommendation engine knows only the PAN and bureau checks today.
    const reject = adverse.some((v) => v.type === ("PROMOTER_BACKGROUND" satisfies VerificationKind) && v.outcome === "NEGATIVE");
    return { outcome: reject ? "REJECT" : "REFER", reasons: adverse.map((v) => `${v.type}_${v.outcome}`) };
  }
  return b.score! < 650 ? { outcome: "REFER", reasons: ["BUREAU_SCORE_BELOW_650", "BUREAU_DPD_30_PLUS"] } : { outcome: "APPROVE", reasons: ["ALL_CHECKS_CLEAR"] };
}

const seed = structuredClone({ cases, verifications, approvals, audit });
export function resetDemo(): void {
  const fresh = structuredClone(seed);
  cases.splice(0, cases.length, ...fresh.cases);
  verifications.splice(0, verifications.length, ...fresh.verifications);
  approvals.splice(0, approvals.length, ...fresh.approvals);
  audit.splice(0, audit.length, ...fresh.audit);
}

export const demoApi: Api = {
  async listCases() {
    need("credit_officer", "sanction_authority", "auditor", "verification_ops");
    return cases.map(({ person: _p, checks: _k, documents: _d, createdAt: _c, score: _s, details: _e, story: _t, ...row }) => copy(row));
  },
  async assignToMe(ids) {
    need("credit_officer", "verification_ops");
    for (const c of ids.map(find)) {
      log(me.username, "CASE_ASSIGNED", c.reference, c.assignedTo ?? "Unassigned", me.username, null, c.id);
      c.assignedTo = me.username;
    }
  },
  async getCase(id): Promise<CaseDetail> {
    need("credit_officer", "sanction_authority", "auditor", "verification_ops");
    const c = find(id);
    return copy({ id: c.id, applicantId: c.person.id, product: c.product, status: c.status, createdAt: c.createdAt, checks: c.checks, reference: c.reference, amount: c.amount, branch: c.branch, details: c.details });
  },
  async getApplicant(id) {
    const c = cases.find((x) => x.person.id === id)!;
    const { pan, mobile, account, ...rest } = c.person;
    return { ...rest, panMasked: maskTail(pan), mobileMasked: maskTail(mobile), accountMasked: maskTail(account) };
  },
  async reveal(id, field) {
    need("credit_officer", "sanction_authority", "verification_ops");
    const c = cases.find((x) => x.person.id === id)!;
    log(me.username, "PII_VIEWED", c.reference, null, null, `Revealed ${field}`, c.id);
    return c.person[field];
  },
  async runCheck(caseId, checkId) {
    need("credit_officer");
    const c = find(caseId);
    const k = c.checks.find((x) => x.id === checkId)!;
    if (c.status === "AWAITING_CONSENT") throw new ApiError("CONSENT_NONE", `no valid consent for ${k.kind}/${k.purpose}`);
    if (k.status !== "PENDING") throw new ApiError("CHECK_COMPLETED", "check already completed");
    Object.assign(k, { status: "SUCCEEDED", attempts: k.attempts + 1, vendorRef: "SBX-NEW", completedAt: new Date().toISOString() });
    log(me.username, "CHECK_COMPLETED", c.reference, "PENDING", "SUCCEEDED", k.provider, c.id);
    readyIfDone(c);
    return { status: k.status, message: null };
  },
  async checkResult(caseId, checkId) {
    const c = find(caseId);
    log(me.username, "CHECK_RESULT_VIEWED", c.reference, null, null, null, c.id);
    return resultOf(c, c.checks.find((k) => k.id === checkId)!);
  },
  async recommendation(caseId) { return recommend(find(caseId)); },
  async proposeDecision(caseId, d) {
    need("credit_officer");
    needReason(d.notes);
    const c = find(caseId);
    if (c.status !== "READY_FOR_DECISION") throw new ApiError("CASE_NOT_READY", `case is ${c.status}; all mandatory checks must be complete`);
    const rec = recommend(c).outcome;
    if (d.outcome !== rec && !d.reasonCodes.length) throw new ApiError("OVERRIDE_NEEDS_REASON", `decision differs from recommendation ${rec}; give reason codes`);
    propose(c, d.outcome, rec, d.reasonCodes, me.username, new Date().toISOString(), d.notes);
  },
  async listApprovals() {
    need("sanction_authority", "bank_admin", "auditor");
    return copy(approvals.filter((a) => a.status === "PENDING"));
  },
  async decideApproval(id, approve, reason) {
    needReason(reason);
    const a = approvals.find((x) => x.id === id);
    if (!a || a.status !== "PENDING") throw new ApiError("APPROVAL_NOT_PENDING", "this request is no longer pending");
    need(a.type === "CASE_DECISION" ? "sanction_authority" : "bank_admin");
    if (a.maker === me.username) throw new ApiError("SELF_APPROVAL_FORBIDDEN", "maker cannot approve or reject their own request");
    a.status = approve ? "APPROVED" : "REJECTED";
    const c = a.caseId ? find(a.caseId) : null;
    log(me.username, approve ? "APPROVAL_APPROVED" : "APPROVAL_REJECTED", c?.reference ?? a.targetId, "PENDING", a.status, reason, c?.id ?? null);
    if (c) setStatus(c, approve ? "DECIDED" : "READY_FOR_DECISION", me.username, null);
  },
  async listDocuments(caseId) { return copy(find(caseId).documents); },
  async uploadDocument(caseId, type, file) {
    need("credit_officer", "verification_ops");
    const c = find(caseId);
    c.documents.push({
      id: crypto.randomUUID(), name: file.name, type, mime: file.type, url: URL.createObjectURL(file), uploadedBy: me.username,
      uploadedAt: new Date().toISOString(), status: "PENDING", reviewReason: null,
    });
    log(me.username, "DOCUMENT_UPLOADED", c.reference, null, type, null, c.id);
  },
  async reviewDocument(caseId, documentId, status: DocumentStatus, reason) {
    need("credit_officer", "verification_ops");
    needReason(reason);
    const c = find(caseId);
    const d = c.documents.find((x) => x.id === documentId)!;
    log(me.username, "DOCUMENT_REVIEWED", `${c.reference} ${d.type}`, d.status, status, reason, c.id);
    Object.assign(d, { status, reviewReason: reason });
  },
  async listVerifications(caseId) {
    need("credit_officer", "sanction_authority", "auditor", "verification_ops");
    return copy(verifications.filter((v) => !caseId || v.caseId === caseId));
  },
  async completeVerification(id, outcome, reason) {
    need("verification_ops");
    needReason(reason);
    const v = verifications.find((x) => x.id === id);
    if (!v || v.status !== "SUBMITTED") throw new ApiError("NOT_REVIEWABLE", "there is no report waiting for review");
    Object.assign(v, { status: "COMPLETED", outcome, reason, completedBy: me.username, completedAt: new Date().toISOString() });
    log(me.username, "VERIFICATION_COMPLETED", `${v.reference} ${v.label}`, "SUBMITTED", outcome, reason, v.caseId);
    readyIfDone(find(v.caseId));
  },
  async listAudit(caseId) {
    return audit.filter((e) => !caseId || e.caseId === caseId).map(({ caseId: _c, ...e }) => e).reverse();
  },
  async verifyAudit() {
    need("auditor");
    return { intact: true, events: audit.length, firstBrokenSeq: null, headHash: "demo" };
  },
};
