// Provider setup screen. The access token stays in memory; secrets are sent once and never read back.
const $ = (s) => document.querySelector(s);
const NAMES = {
  KYC_PROTEAN_PAN: ["PAN verification", "Protean (NSDL)"], AA_SETU: ["Bank statements", "Setu Account Aggregator"],
  BUREAU_CIBIL: ["Credit bureau", "TransUnion CIBIL"], BUREAU_EXPERIAN: ["Credit bureau", "Experian"],
  BUREAU_EQUIFAX: ["Credit bureau", "Equifax"], BUREAU_CRIF: ["Credit bureau", "CRIF High Mark"],
  BUREAU_SANDBOX: ["Credit bureau", "practice"], KYC_SANDBOX: ["PAN verification", "practice"],
  AADHAAR_SANDBOX: ["Aadhaar OTP", "practice"], AA_SANDBOX: ["Bank statements", "practice"], SMS_SANDBOX: ["SMS", "practice"],
};
const ENV = { SANDBOX: "Sandbox", UAT: "Provider test (UAT)", PRODUCTION: "Live" };
const name = (p) => (NAMES[p] || [p, ""]).filter(Boolean).join(", ");
const here = location.origin + "/setup/";
let token = null;
let me = null;

function el(tag, props = {}, ...children) {
  const n = Object.assign(document.createElement(tag), props);
  n.append(...children.filter((c) => c !== null && c !== undefined));
  return n;
}
function notice(text, cls = "") {
  $("#notice").hidden = !text;
  $("#notice").textContent = text || "";
  $("#notice").className = cls;
}
const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const random = () => b64url(crypto.getRandomValues(new Uint8Array(32)));

async function signInConfig(bank) {
  const r = await fetch("sign-in?bank=" + encodeURIComponent(bank));
  if (!r.ok) throw new Error("We do not know that bank code.");
  return r.json();
}
async function startSignIn(bank) {
  const c = await signInConfig(bank);
  const verifier = random();
  const state = random();
  sessionStorage.setItem("signin", JSON.stringify({ verifier, state, bank }));
  const challenge = b64url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
  location.assign(c.issuer + "/protocol/openid-connect/auth?" + new URLSearchParams({
    client_id: c.clientId, redirect_uri: here, response_type: "code", scope: "openid", state,
    code_challenge: challenge, code_challenge_method: "S256",
  }));
}
async function finishSignIn(params) {
  const saved = JSON.parse(sessionStorage.getItem("signin") || "null");
  sessionStorage.removeItem("signin");
  history.replaceState(null, "", here + (saved ? "?bank=" + encodeURIComponent(saved.bank) : ""));
  if (!saved || params.get("state") !== saved.state || !params.get("code")) throw new Error("Sign-in did not finish. Please try again.");
  const c = await signInConfig(saved.bank);
  const r = await fetch(c.issuer + "/protocol/openid-connect/token", {
    method: "POST",
    body: new URLSearchParams({ grant_type: "authorization_code", client_id: c.clientId, redirect_uri: here, code: params.get("code"), code_verifier: saved.verifier }),
  });
  if (!r.ok) throw new Error("Sign-in did not finish. Please try again.");
  const t = await r.json();
  token = t.access_token;
  me = JSON.parse(atob(token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
  me.bank = saved.bank;
  me.logout = c.issuer + "/protocol/openid-connect/logout?" + new URLSearchParams({ client_id: c.clientId, id_token_hint: t.id_token || "", post_logout_redirect_uri: here });
}
async function api(method, path, body) {
  const r = await fetch("/api/v1" + path, {
    method,
    headers: { Authorization: "Bearer " + token, ...(body ? { "Content-Type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (r.status === 401) {
    showSignIn("Your session ended. Sign in again.");
    throw new Error("");
  }
  const text = await r.text();
  const data = text ? JSON.parse(text) : null;
  if (!r.ok) throw new Error(r.status === 403 ? "Only a bank administrator can do this." : (data && data.detail) || "Something went wrong.");
  return data;
}
const act = (button, fn) => async () => {
  button.disabled = true;
  try {
    await fn();
  } catch (e) {
    if (e.message) notice(e.message, "bad");
  } finally {
    button.disabled = false;
  }
};
function button(label, fn, cls = "") {
  const b = el("button", { type: "button", textContent: label, className: cls });
  b.onclick = act(b, fn);
  return b;
}

function form(p, pending) {
  const inputs = {};
  const env = el("select", {}, ...p.environments.map((e) => el("option", { value: e, textContent: ENV[e] })));
  const f = el("form", { autocomplete: "off" });
  f.append(el("label", {}, "Environment", env));
  for (const field of p.fields) {
    const file = field.type.endsWith("_FILE");
    const input = el("input", { type: file ? "file" : field.type === "SECRET" ? "password" : "text", required: field.required, autocomplete: "off" });
    inputs[field.key] = input;
    f.append(el("label", {}, field.label, input));
  }
  const save = el("button", { type: "submit", textContent: "Save credentials" });
  f.append(el("div", { className: "actions" }, save));
  f.onsubmit = (ev) => {
    ev.preventDefault();
    act(save, async () => {
      const values = {};
      for (const [k, i] of Object.entries(inputs)) values[k] = i.type === "file" ? (i.files[0] ? await i.files[0].text() : "") : i.value;
      await api("PUT", `/admin/providers/${p.provider}/credentials`, { environment: env.value, values });
      f.reset();
      notice("Saved and encrypted. Now test the connection.", "good");
      await refresh();
    })();
  };
  const saved = Boolean(p.latest);
  const d = el("details", { open: !saved && !pending }, el("summary", { textContent: saved ? "Replace credentials" : "Enter credentials" }), f);
  return d;
}

function card(p, pending) {
  const c = p.latest;
  const replaced = p.live && c && c.id !== p.liveCredentialId && !p.synthetic;
  const state = pending ? "Waiting for approval" : p.live ? "Connected, " + (p.synthetic ? "practice" : ENV[p.liveEnvironment]) : c ? (c.testOk ? "Tested" : c.testMessage ? "Test failed" : "Saved, not tested") : "Not set up";
  const n = el("article", { className: "card" }, el("header", {}, el("h3", { textContent: name(p.provider) }), el("span", { className: "state" + (p.live && !pending ? " live" : ""), textContent: state })));
  if (p.simulated) n.append(el("p", { className: "meta warn", textContent: "Demo: the sandbox is our simulator, not the real provider." }));
  if (c && !p.synthetic) {
    n.append(el("p", { className: "meta", textContent: `Credentials ${c.fingerprint}, ${ENV[c.environment]}, saved ${new Date(c.savedAt).toLocaleString()}` }));
    if (c.testMessage) n.append(el("p", { className: c.testOk ? "good" : "bad", textContent: c.testMessage }));
  }
  if (!p.synthetic) n.append(form(p, pending));
  const actions = el("div", { className: "actions" });
  const env = p.synthetic ? "SANDBOX" : c && c.environment;
  if (c && !p.synthetic && !pending) {
    actions.append(button("Test connection", async () => {
      const r = await api("POST", `/admin/providers/${p.provider}/test`);
      notice(r.ok ? "Connection works." : "Connection failed: " + r.safeMessage, r.ok ? "good" : "bad");
      await refresh();
    }, c.testOk ? "quiet" : ""));
  }
  const ask = (enabled, environment) => async () => {
    await api("PUT", `/admin/providers/${p.provider}`, { environment, enabled });
    notice("Sent. A second administrator must approve it.", "good");
    await refresh();
  };
  if (!pending && (p.synthetic ? !p.live : c && c.testOk && (!p.live || replaced))) actions.append(button(replaced ? "Use new credentials" : "Connect", ask(true, env)));
  if (!pending && p.live) actions.append(button("Disconnect", ask(false, p.liveEnvironment), "quiet"));
  if (actions.childNodes.length) n.append(actions);
  return n;
}

function approval(a) {
  const mine = a.maker === me.sub;
  const what = `${a.payload.enabled ? "Connect" : "Disconnect"} ${name(a.targetId)} (${ENV[a.payload.environment]})`;
  const li = el("li", { className: "card" }, el("h3", { textContent: what }), el("p", { className: "meta", textContent: `Asked ${new Date(a.madeAt).toLocaleString()}` }));
  if (mine) {
    li.append(el("p", { textContent: "You asked for this, so another administrator must approve it." }));
  } else {
    const decide = (path, done) => async () => {
      await api("POST", `/approvals/${a.id}/${path}`, { note: "" });
      notice(done, "good");
      await refresh();
    };
    li.append(el("div", { className: "actions" }, button("Approve", decide("approve", "Approved.")), button("Reject", decide("reject", "Rejected."), "quiet")));
  }
  return li;
}

async function refresh() {
  const [providers, approvals] = await Promise.all([api("GET", "/admin/providers"), api("GET", "/approvals")]);
  const mine = approvals.filter((a) => a.type === "PROVIDER_CONFIG_CHANGE");
  const pending = new Set(mine.map((a) => a.targetId));
  $("#approvals").hidden = !mine.length;
  $("#approvals ul").replaceChildren(...mine.map(approval));
  const cards = (f) => providers.filter(f).map((p) => card(p, pending.has(p.provider)));
  $("#ready").replaceChildren(...cards((p) => !p.synthetic && p.readiness === "READY"));
  $("#waiting").replaceChildren(...providers.filter((p) => p.readiness !== "READY").map((p) => el("li", { textContent: name(p.provider) })));
  const practice = cards((p) => p.synthetic && p.kind !== "SMS");
  $("#practice").replaceChildren(...practice);
  $("#practice-section").hidden = !practice.length;
}
function showSignIn(message) {
  token = null;
  $("#app").hidden = true;
  $("#signout").hidden = true;
  $("#who").textContent = "";
  $("#signin").hidden = false;
  $("#bank").value = new URLSearchParams(location.search).get("bank") || "";
  notice(message || "", message ? "bad" : "");
}

$("#signin-go").onclick = act($("#signin-go"), () => startSignIn($("#bank").value.trim()));
$("#signout").onclick = () => location.assign(me.logout);
const params = new URLSearchParams(location.search);
if (params.has("state")) {
  try {
    await finishSignIn(params);
    $("#who").textContent = `${me.preferred_username || ""} at ${me.bank}`;
    $("#signout").hidden = false;
    await refresh();
    $("#app").hidden = false;
  } catch (e) {
    showSignIn(e.message);
  }
} else {
  showSignIn();
}
