// Demo page server. Signs in as the demo staff and passes the page's calls to the real API.
import { createServer } from "node:http";
import { readdir, readFile } from "node:fs/promises";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
import { createHash, timingSafeEqual } from "node:crypto";

const { API_URL, TOKEN_URL } = process.env;
// Set only when the page is on a public address (deploy/azure). The page can act as bank admin, so it then needs a password.
const { PUBLIC_HOST, DEMO_USER, DEMO_PASSWORD } = process.env;
if (PUBLIC_HOST && !(DEMO_USER && DEMO_PASSWORD)) throw new Error("PUBLIC_HOST needs DEMO_USER and DEMO_PASSWORD");
const sha = (s) => createHash("sha256").update(s).digest();
const LOGIN = DEMO_PASSWORD && sha("Basic " + Buffer.from(`${DEMO_USER}:${DEMO_PASSWORD}`).toString("base64"));
const STAFF = ["admin1", "admin2", "officer1", "sanction1", "auditor1"];
const PASSWORD = "Local-Dev-Only-1!"; // the seeded demo password, also in the local realm file
const FILES = { "/walkthrough": ["index.html", "text/html"], "/demo.js": ["demo.js", "text/javascript"], "/demo.css": ["demo.css", "text/css"] };
const PAGE_CSP = "default-src 'self'; frame-ancestors 'none'";

// Bank staff screens (apps/web, sample data only), built into dist/ by deploy/azure/Dockerfile.page.
// Only files found here at startup are served, so no request path can reach anything else.
const DIST = new URL("dist/", import.meta.url);
const SCREENS_CSP = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; frame-src 'self' blob: data:; frame-ancestors 'none'";
const TYPES = { html: "text/html; charset=utf-8", js: "text/javascript; charset=utf-8", css: "text/css; charset=utf-8", txt: "text/plain; charset=utf-8", woff2: "font/woff2" };
const screens = new Map();
for (const f of await readdir(DIST, { recursive: true, withFileTypes: true }).catch(() => [])) {
  const type = TYPES[f.name.split(".").pop()];
  if (!f.isFile() || !type) continue;
  const file = pathToFileURL(join(f.parentPath, f.name));
  const path = file.href.slice(DIST.href.length);
  screens.set(path === "index.html" ? "/" : "/" + path, { file, type });
}
if (!screens.has("/")) FILES["/"] = FILES["/walkthrough"]; // no build here: keep the 8-step page as the start page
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
  if (LOGIN && !timingSafeEqual(sha(req.headers.authorization ?? ""), LOGIN)) {
    res.setHeader("WWW-Authenticate", 'Basic realm="Demo", charset="UTF-8"');
    return json(res, 401, {});
  }
  // Only this page may use the demo sign-ins: refuse other host names and other sites' requests.
  const host = req.headers.host ?? "";
  if (!/^(localhost|127\.0\.0\.1):8090$/.test(host) && !(PUBLIC_HOST && host === PUBLIC_HOST)) return json(res, 403, {});
  const screen = req.method === "GET" && screens.get(req.url.split("?")[0]);
  if (screen) {
    const cache = req.url.startsWith("/assets/") ? "private, max-age=31536000, immutable" : "no-cache";
    res.writeHead(200, { "Content-Type": screen.type, "Content-Security-Policy": SCREENS_CSP, "X-Content-Type-Options": "nosniff", "Cache-Control": cache });
    return res.end(await readFile(screen.file));
  }
  if (req.method === "GET" && FILES[req.url]) {
    const [name, type] = FILES[req.url];
    res.writeHead(200, { "Content-Type": type + "; charset=utf-8", "Content-Security-Policy": PAGE_CSP, "X-Content-Type-Options": "nosniff" });
    const file = await readFile(new URL(name, import.meta.url));
    // The header links need sign-in addresses that exist only on a local computer.
    return res.end(PUBLIC_HOST && name === "index.html" ? file.toString().replace(/<nav>[\s\S]*?<\/nav>/, "") : file);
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
