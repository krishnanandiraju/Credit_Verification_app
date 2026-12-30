import { afterEach, beforeEach, expect, it, vi } from "vitest";

vi.mock("../../src/auth", () => ({ accessToken: async () => "token", signIn: vi.fn() }));
import { liveApi } from "../../src/api/live";
import { EndpointMissing } from "../../src/api/types";

const calls: { url: string; init: RequestInit }[] = [];
let answers: [number, unknown][] = [];
beforeEach(() => {
  calls.length = 0;
  vi.stubGlobal("fetch", async (url: string, init: RequestInit) => {
    calls.push({ url, init });
    const [status, body] = answers.shift()!;
    return new Response(JSON.stringify(body), { status });
  });
});
afterEach(() => vi.unstubAllGlobals());

const person = { id: "a1", fullName: "Test Person", dateOfBirth: null, gender: null, pan: "ABCPX1234Z", mobile: "9000000011", address: null, aadhaarLast4: "1234" };

it("drops full identifiers before the applicant reaches a screen", async () => {
  answers = [[200, person]];
  const a = await liveApi.getApplicant("a1");
  expect(JSON.stringify(a)).not.toMatch(/ABCPX1234Z|9000000011/);
  expect(a.panMasked).toBe("XXXXXX234Z");
});
it("names the revealed field in the audited read", async () => {
  answers = [[200, person]];
  expect(await liveApi.reveal("a1", "pan")).toBe("ABCPX1234Z");
  expect(calls[0]!.url).toBe("/api/v1/applicants/a1?reason=REVEAL_PAN");
});
it("sends the reason with an approval", async () => {
  answers = [[200, { status: "DONE" }], [200, []]];
  await liveApi.decideApproval("p1", true, "Income checked");
  expect(calls[0]!.url).toBe("/api/v1/approvals/p1/approve");
  expect(calls[0]!.init.body).toBe('{"note":"Income checked"}');
});
it("does not report success when the request had expired", async () => {
  answers = [[200, { status: "DONE" }], [200, [{ id: "p1" }]]];
  await expect(liveApi.decideApproval("p1", true, "Income checked")).rejects.toMatchObject({ code: "APPROVAL_EXPIRED" });
});
it("keeps the server's rule code", async () => {
  answers = [[409, { code: "SELF_APPROVAL_FORBIDDEN", detail: "maker cannot approve or reject their own request" }]];
  await expect(liveApi.decideApproval("p1", true, "Income checked")).rejects.toMatchObject({ code: "SELF_APPROVAL_FORBIDDEN" });
});
it("fails loudly, without calling the server, where no endpoint exists", async () => {
  await expect(liveApi.listCases()).rejects.toBeInstanceOf(EndpointMissing);
  await expect(liveApi.listDocuments("c1")).rejects.toBeInstanceOf(EndpointMissing);
  expect(calls).toHaveLength(0);
});
