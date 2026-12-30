/**
 * What each role sees. The API is the real gate; this only hides what the API would refuse.
 * verification_ops comes from the proposed design in docs PR #3 and is not in Keycloak or the API yet.
 */
export type Role = "credit_officer" | "sanction_authority" | "bank_admin" | "auditor" | "verification_ops";

const has = (roles: readonly string[], ...allowed: Role[]) => allowed.some((r) => roles.includes(r));

export const can = {
  readCases: (r: readonly string[]) => has(r, "credit_officer", "sanction_authority", "auditor", "verification_ops"),
  revealPii: (r: readonly string[]) => has(r, "credit_officer", "sanction_authority", "verification_ops"),
  reviewDocuments: (r: readonly string[]) => has(r, "credit_officer", "verification_ops"),
  completeVerification: (r: readonly string[]) => has(r, "verification_ops"),
  runChecks: (r: readonly string[]) => has(r, "credit_officer"),
  proposeDecision: (r: readonly string[]) => has(r, "credit_officer"),
  viewApprovals: (r: readonly string[]) => has(r, "sanction_authority", "bank_admin", "auditor"),
  decideApproval: (r: readonly string[], type: string) => has(r, type === "CASE_DECISION" ? "sanction_authority" : "bank_admin"),
  viewAuditLog: (r: readonly string[]) => has(r, "auditor"),
};

export const ROLE_LABEL: Record<Role, string> = {
  credit_officer: "Loan officer",
  sanction_authority: "Sanction authority",
  bank_admin: "Bank admin",
  auditor: "Auditor",
  verification_ops: "Verifier",
};
export const roleLabel = (roles: readonly string[]) =>
  roles.filter((r): r is Role => r in ROLE_LABEL).map((r) => ROLE_LABEL[r]).join(", ") || "No role";
