// Walks one loan case through the real API. Nothing here decides an outcome: every result shown came back from the app.
const PEOPLE = {
  admin1: "Administrator 1", admin2: "Administrator 2", officer1: "Credit officer", sanction1: "Sanctioning authority", auditor1: "Auditor",
};
const APPLICANTS = [
  { label: "Asha Rao, clean record", fullName: "Asha Rao", pan: "ABCPS3456F", mobile: "9000000011" },
  { label: "Ravi Kumar, loan written off", fullName: "Ravi Kumar", pan: "ABCPE2222F", mobile: "9000000012" },
  { label: "Meena Iyer, too little credit history", fullName: "Meena Iyer", pan: "ABCPK1111F", mobile: "9000000013" },
  { label: "Imran Shaikh, PAN not active", fullName: "Imran Shaikh", pan: "ABCPE5555F", mobile: "9000000014" },
];
const PRODUCT = "HOME_LOAN";
const CHECKS = [
  { kind: "KYC", provider: "KYC_SANDBOX", purpose: "KYC_VERIFICATION", label: "PAN" },
  { kind: "BUREAU", provider: "BUREAU_SANDBOX", purpose: "CREDIT_APPRAISAL", label: "Credit bureau" },
  { kind: "ACCOUNT_AGGREGATOR", provider: "AA_SANDBOX", purpose: "INCOME_VERIFICATION", label: "Bank statement" },
];
const labelOf = (kind) => CHECKS.find((c) => c.kind === kind).label;
const REASONS = {
  ALL_CHECKS_CLEAR: "all checks are clear", BUREAU_SUIT_FILED: "a lender has filed a suit", BUREAU_WRITTEN_OFF: "a past loan was written off",
  BUREAU_THIN_FILE: "too little credit history", PAN_INOPERATIVE: "the PAN is not active", BUREAU_SCORE_BELOW_650: "the score is below 650",
  BUREAU_DPD_90_PLUS: "a payment was 90 or more days late", BUREAU_DPD_30_PLUS: "a payment was 30 or more days late",
};
const OUTCOMES = { APPROVE: ["Approve", "good"], REFER: ["Refer for review", "warn"], REJECT: ["Reject", "bad"] };
const rupees = (n) => "₹" + Number(n).toLocaleString("en-IN");

let calls = []; // calls made by the running step, shown under it
let state = {};

function el(tag, props = {}, ...children) {
  const n = Object.assign(document.createElement(tag), props);
  n.append(...children.filter((c) => c != null));
  return n;
}
const text = (t, className = "") => el("p", { textContent: t, className });

/** One real API call as a member of staff. Returns the status and body, whatever they are. */
async function raw(as, method, path, body) {
  const r = await fetch("/call", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ as, method, path, body }) });
  if (!r.ok) throw new Error("The app did not answer. Check that Docker is still running.");
  const answer = await r.json();
  calls.push(`${PEOPLE[as]}: ${method} /api/v1${path}${body ? "\n" + JSON.stringify(body, null, 2) : ""}\n\n${answer.status}\n${JSON.stringify(answer.body, null, 2)}`);
  return answer;
}
async function call(as, method, path, body) {
  const a = await raw(as, method, path, body);
  if (a.status >= 400) throw new Error(a.body?.detail || `The app answered ${a.status}.`);
  return a.body;
}
/** For steps that show a rule: the app must refuse, otherwise the demo says so. */
async function expectRefusal(...args) {
  const a = await raw(...args);
  if (a.status < 400) throw new Error("The app allowed this, but it should have refused.");
  return text(`Refused by the app (${a.status} ${a.body.code}): ${a.body.detail}.`, "bad");
}

function table(head, rows) {
  return el("div", { className: "scroll" }, el("table", {},
    el("thead", {}, el("tr", {}, ...head.map((h) => el("th", { textContent: h, scope: "col" })))),
    el("tbody", {}, ...rows.map((r) => el("tr", {}, ...r.map((c) => el("td", {}, c)))))));
}

function finding(kind, r) {
  if (kind === "KYC") return `${r.valid ? "Valid" : "Not valid"}, ${r.status.toLowerCase()}, name match ${r.nameMatchScore}%`;
  if (kind === "BUREAU") {
    const alerts = r.alerts.length ? ", " + r.alerts.map((a) => a.toLowerCase().replaceAll("_", " ")).join(", ") : "";
    return r.score == null ? "Too little history for a score" + alerts : `Score ${r.score}, ${r.accounts.length} loan account(s)${alerts}`;
  }
  const s = r.statements[0];
  return `Average monthly credit ${rupees(s.avgMonthlyCredit)}, existing EMI ${rupees(s.monthlyEmiOutflow)}, ${s.bounceCount} bounced payment(s)`;
}

const STEPS = [
  {
    title: "The bank sets its rules", who: "Administrators 1 and 2",
    about: "One administrator asks to connect the providers and to require three checks for every home loan. A different administrator must approve.",
    button: "Set the rules",
    async run() {
      const wanted = [
        ...CHECKS.map((c) => ({ target: c.provider, path: `/admin/providers/${c.provider}`, body: { environment: "SANDBOX", enabled: true }, what: `Connect ${c.label} (practice data)` })),
        { target: PRODUCT, path: `/admin/check-policies/${PRODUCT}`, body: { requiredChecks: CHECKS.map((c) => c.kind) }, what: "Require all three checks for home loans" },
      ];
      const live = new Set((await call("admin1", "GET", "/admin/providers")).filter((p) => p.live).map((p) => p.provider));
      const policies = await call("admin1", "GET", "/check-policies");
      if (policies.some((p) => p.product === PRODUCT)) live.add(PRODUCT);
      const rows = [];
      for (const w of wanted) {
        if (live.has(w.target)) {
          rows.push([w.what, "Already in place"]);
          continue;
        }
        let pending = (await call("admin1", "GET", "/approvals")).find((a) => a.targetId === w.target)?.id;
        pending ??= (await call("admin1", "PUT", w.path, w.body)).approvalId;
        // If administrator 2 asked for it on the setup screen, administrator 1 approves instead.
        const a = await raw("admin2", "POST", `/approvals/${pending}/approve`, { note: "demo" });
        const by = a.body?.code === "SELF_APPROVAL_FORBIDDEN" ? "admin1" : "admin2";
        if (by === "admin1") await call("admin1", "POST", `/approvals/${pending}/approve`, { note: "demo" });
        else if (a.status >= 400) throw new Error(a.body?.detail);
        rows.push([w.what, `Approved by ${PEOPLE[by].toLowerCase()}`]);
      }
      return [table(["Change", "Result"], rows)];
    },
  },
  {
    title: "The officer opens a loan case", who: "Credit officer",
    about: "Pick an applicant. Each one leads to a different result.",
    button: "Open the case",
    controls: () => el("label", {}, "Applicant", el("select", { id: "applicant" }, ...APPLICANTS.map((a, i) => el("option", { value: i, textContent: a.label })))),
    async run() {
      const { label, ...a } = APPLICANTS[document.querySelector("#applicant").value];
      const applicant = await call("officer1", "POST", "/applicants", { ...a, dateOfBirth: "1988-04-12", address: "12 Sample Street, Hyderabad" });
      const opened = await call("officer1", "POST", "/cases", { applicantId: applicant.id, product: PRODUCT, checks: CHECKS.map(({ kind, provider, purpose }) => ({ kind, provider, purpose, mandatory: true })) });
      state = { applicantId: applicant.id, caseId: opened.id };
      const seen = await call("officer1", "GET", `/applicants/${applicant.id}`);
      const c = await call("officer1", "GET", `/cases/${opened.id}`);
      state.checks = c.checks;
      return [text(`Home loan case opened for ${seen.fullName}, PAN ${seen.pan}. Status: ${c.status.toLowerCase().replaceAll("_", " ")}.`, "good")];
    },
  },
  {
    title: "The officer tries a bureau check without consent", who: "Credit officer",
    about: "The applicant has not given consent yet, so the app should refuse.",
    button: "Try the check",
    async run() {
      const check = state.checks.find((c) => c.kind === "BUREAU");
      return [await expectRefusal("officer1", "POST", `/cases/${state.caseId}/checks/${check.id}/run`)];
    },
  },
  {
    title: "Consent is recorded and the checks run", who: "Credit officer",
    about: "Consent covers these three checks for 30 days.",
    button: "Record consent and run checks",
    async run() {
      const hash = [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode("demo consent form")))].map((b) => b.toString(16).padStart(2, "0")).join("");
      await call("officer1", "POST", `/applicants/${state.applicantId}/consents`, {
        purposes: CHECKS.map((c) => c.purpose), dataSources: CHECKS.map((c) => c.kind), noticeVersion: "demo-1", language: "en",
        channel: "WET_SIGNATURE_SCAN", validUntil: new Date(Date.now() + 30 * 86400000).toISOString(), artefactSha256: hash,
      });
      const rows = [];
      for (const c of state.checks) {
        const run = await call("officer1", "POST", `/cases/${state.caseId}/checks/${c.id}/run`);
        rows.push([labelOf(c.kind), run.status === "SUCCEEDED"
          ? finding(c.kind, await call("officer1", "GET", `/cases/${state.caseId}/checks/${c.id}/result`)) : run.message || run.status]);
      }
      return [table(["Check", "Result (made-up data)"], rows)];
    },
  },
  {
    title: "The app recommends, the officer proposes", who: "Credit officer",
    about: "The app only recommends. The officer makes the proposal, here the same as the recommendation.",
    button: "Get the recommendation and propose",
    async run() {
      const r = await call("officer1", "GET", `/cases/${state.caseId}/recommendation`);
      const [label, tone] = OUTCOMES[r.outcome];
      state.approvalId = (await call("officer1", "POST", `/cases/${state.caseId}/decision`, { outcome: r.outcome, reasonCodes: r.outcome === "APPROVE" ? [] : r.reasons, notes: "Demo" })).approvalId;
      state.outcome = label;
      return [text(`Recommendation: ${label}`, tone), text("Because " + r.reasons.map((x) => REASONS[x] ?? x).join(", and ") + "."), text("The officer's proposal now waits for the sanctioning authority.")];
    },
  },
  {
    title: "The officer tries to approve the proposal", who: "Credit officer",
    about: "Officers can propose a decision but not approve one, so the app should refuse.",
    button: "Try to approve",
    run: async () => [await expectRefusal("officer1", "POST", `/approvals/${state.approvalId}/approve`, { note: "demo" })],
  },
  {
    title: "The sanctioning authority confirms", who: "Sanctioning authority",
    about: "A different person confirms the proposal, and the case is decided.",
    button: "Confirm the decision",
    async run() {
      await call("sanction1", "POST", `/approvals/${state.approvalId}/approve`, { note: "demo" });
      const c = await call("sanction1", "GET", `/cases/${state.caseId}`);
      return [text(`Case ${c.status.toLowerCase()}: ${state.outcome}.`, "good")];
    },
  },
  {
    title: "The auditor checks the record", who: "Auditor",
    about: "Every action above, including the refused check, is in a log where each entry is locked to the one before it.",
    button: "Verify the log",
    async run() {
      const v = await call("auditor1", "GET", "/audit/verify");
      return [v.intact ? text(`${v.events} entries checked. Nothing has been changed or removed.`, "good") : text(`The log is broken at entry ${v.firstBrokenSeq}.`, "bad")];
    },
  },
];

const views = STEPS.map((step, i) => {
  const button = el("button", { type: "button", textContent: step.button });
  const out = el("div", { ariaLive: "polite" });
  const node = el("li", { className: "step" }, el("h2", { textContent: `${i + 1}. ${step.title}` }), text(step.who, "who"), text(step.about),
    el("div", { className: "actions" }, step.controls?.(), button), out);
  button.onclick = async () => {
    button.disabled = true;
    out.replaceChildren();
    calls = [];
    let ok = false;
    let shown;
    try {
      shown = await step.run();
      ok = true;
    } catch (e) {
      shown = [text(e.message, "bad")];
    }
    out.replaceChildren(...shown, el("details", {}, el("summary", { textContent: "Show the API calls" }), el("pre", { textContent: calls.join("\n\n----\n\n") })));
    if (ok && i === 1) for (const v of views.slice(2)) v.reset(); // a new case starts the later steps again
    // Steps 1 and 2 can be repeated; the rest happen once per case.
    if (!ok || i < 2) button.disabled = false;
    if (ok) views[i + 1]?.enable();
  };
  const setWaiting = (w) => { button.disabled = w; node.classList.toggle("waiting", w); };
  return { node, enable: () => setWaiting(false), reset: () => { setWaiting(true); out.replaceChildren(); } };
});
views.slice(1).forEach((v) => v.reset());
document.querySelector("#steps").append(...views.map((v) => v.node));

async function waitUntilReady() {
  const { ready } = await fetch("/ready").then((r) => r.json()).catch(() => ({ ready: false }));
  if (!ready) return setTimeout(waitUntilReady, 2000);
  document.querySelector("#starting").hidden = true;
  document.querySelector("#steps").hidden = false;
}
waitUntilReady();
