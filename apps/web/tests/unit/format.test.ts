import { describe, expect, it } from "vitest";
import { aadhaar, containsIdentifier, dateTime, humanise, inr, maskTail, NONE } from "../../src/format";
import { can } from "../../src/permissions";

describe("display rules", () => {
  it("groups rupees the Indian way", () => {
    expect(inr(1234567)).toBe("₹12,34,567");
    expect(inr(125000000)).toBe("₹12,50,00,000");
    expect(inr(999.5)).toBe("₹999.5");
    expect(inr(0)).toBe("₹0");
    expect(inr(null)).toBe(NONE);
  });
  it("shows time in IST whatever the computer's time zone", () => {
    expect(dateTime("2026-12-30T20:00:05Z")).toBe("31 Dec 2026, 01:30:05");
  });
  it("masks identifiers and never shows short values in full", () => {
    expect(maskTail("ABCPX1234Z")).toBe("XXXXXX234Z");
    expect(maskTail("1234")).toBe("XXXX");
    expect(maskTail(null)).toBe(NONE);
    expect(aadhaar("1234")).toBe("XXXX XXXX 1234");
  });
  it.each(["PAN is ABCPX1234Z", "aadhaar 2345 6789 0123", "call 9000000011", "a/c 001234567890"])("catches an identifier in a reason: %s", (t) => {
    expect(containsIdentifier(t)).toBe(true);
  });
  it.each(["Income of 78,450 confirmed on 12/11/2026", "Score 712, reference LN-2026-1042"])("allows ordinary reasons: %s", (t) => {
    expect(containsIdentifier(t)).toBe(false);
  });
  it("keeps acronyms readable", () => {
    expect(humanise("MASKED_AADHAAR")).toBe("Masked Aadhaar");
    expect(humanise("KYC_NAME_MISMATCH")).toBe("KYC name mismatch");
  });
});

describe("roles", () => {
  it("lets each approval type be decided only by its own checker role", () => {
    expect(can.decideApproval(["sanction_authority"], "CASE_DECISION")).toBe(true);
    expect(can.decideApproval(["bank_admin"], "CASE_DECISION")).toBe(false);
    expect(can.decideApproval(["sanction_authority"], "PROVIDER_CONFIG_CHANGE")).toBe(false);
  });
  it("does not let auditors or admins reveal identifiers", () => {
    expect(can.revealPii(["auditor"])).toBe(false);
    expect(can.revealPii(["bank_admin"])).toBe(false);
  });
});
