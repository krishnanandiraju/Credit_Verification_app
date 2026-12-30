// Demo page server. Signs in as the demo staff and passes the page's calls to the real API.
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";

const { API_URL, TOKEN_URL } = process.env;
const STAFF = ["admin1", "admin2", "officer1", "sanction1", "auditor1"];
const PASSWORD = "Local-Dev-Only-1!"; // the seeded demo password, also in the local realm file
const FILES = { "/": ["index.html", "text/html"], "/demo.js": ["demo.js", "text/javascript"], "/demo.css": ["demo.css", "text/css"] };
const tokens = new Map();

async function token(user) {
  const saved = tokens.get(user);
  if (saved && saved.until > Date.now()) return saved.value;
  const r = await fetch(TOKEN_URL, {
    method: "POST",
    body: new URLSearchParams({ grant_type: "password", client_id: "cvp-demo", username: user, password: PASSWORD }),
  });
  if (!r.ok) throw new Error(`sign-in as ${user} failed (${r.status})`);
  const t = await r.json();
  tokens.set(user, { value: t.access_token, until: Date.now() + (t.expires_in - 30) * 1000 });
  return t.access_token;
}

async function callApi(user, method, path, body) {
  const r = await fetch(API_URL + "/api/v1" + path, {
    method,
    headers: { Authorization: "Bearer " + (await token(user)), ...(body ? { "Content-Type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await r.text();
  return { status: r.status, body: text ? JSON.parse(text) : null };
}

function json(res, status, value) {
  res.writeHead(status, { "Content-Type": "application/json", "Cache-Control": "no-store" });
  res.end(JSON.stringify(value));
}

async function handle(req, res) {
  // Only this page may use the demo sign-ins: refuse other host names and other sites' requests.
  if (!/^(localhost|127\.0\.0\.1):8090$/.test(req.headers.host ?? "")) return json(res, 403, {});
  if (req.method === "GET" && FILES[req.url]) {
    const [name, type] = FILES[req.url];
    res.writeHead(200, { "Content-Type": type + "; charset=utf-8", "Content-Security-Policy": "default-src 'self'; frame-ancestors 'none'" });
    return res.end(await readFile(new URL(name, import.meta.url)));
  }
  if (req.method === "GET" && req.url === "/ready") {
    try {
      return json(res, 200, { ready: (await callApi("admin1", "GET", "/admin/providers")).status === 200 });
    } catch {
      return json(res, 200, { ready: false });
    }
  }
  if (req.method === "POST" && req.url === "/call" && req.headers["content-type"] === "application/json") {
    let raw = "";
    for await (const chunk of req) raw += chunk;
    const { as, method, path, body } = JSON.parse(raw);
    if (!STAFF.includes(as) || !["GET", "POST", "PUT"].includes(method) || !/^\/[\w\-/?=]*$/.test(path)) return json(res, 400, {});
    return json(res, 200, await callApi(as, method, path, body));
  }
  json(res, 404, {});
}

createServer((req, res) => handle(req, res).catch((e) => {
  console.error(e.message);
  if (!res.headersSent) json(res, 502, {});
})).listen(8090, () => console.log("demo page on http://localhost:8090"));
