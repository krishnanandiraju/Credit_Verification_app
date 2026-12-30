import type { Session } from "./api/types";

/** Keycloak sign-in: authorization code + PKCE. Tokens stay in memory, never in web storage. */
const issuer = import.meta.env.VITE_OIDC_ISSUER ?? "http://localhost:8081/realms/sucb";
const clientId = import.meta.env.VITE_OIDC_CLIENT_ID ?? "cvp-web";
const redirectUri = () => location.origin + "/";
const endpoint = (name: string) => `${issuer}/protocol/openid-connect/${name}`;

interface Tokens { access: string; refresh?: string; id?: string; expiresAt: number }
let tokens: Tokens | null = null;
let refreshing: Promise<void> | null = null;

const b64url = (b: Uint8Array) => btoa(String.fromCharCode(...b)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const random = () => b64url(crypto.getRandomValues(new Uint8Array(32)));

export async function signIn(): Promise<void> {
  tokens = null;
  const verifier = random();
  const state = random();
  sessionStorage.setItem("signin", JSON.stringify({ verifier, state, route: location.hash }));
  const challenge = b64url(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
  location.assign(endpoint("auth") + "?" + new URLSearchParams({
    client_id: clientId, redirect_uri: redirectUri(), response_type: "code", scope: "openid", state,
    code_challenge: challenge, code_challenge_method: "S256",
  }));
}

async function exchange(params: Record<string, string>): Promise<void> {
  const r = await fetch(endpoint("token"), { method: "POST", body: new URLSearchParams({ client_id: clientId, ...params }) });
  if (!r.ok) throw new Error("Sign-in did not finish. Try again.");
  const t = await r.json();
  tokens = { access: t.access_token, refresh: t.refresh_token, id: t.id_token, expiresAt: Date.now() + t.expires_in * 1000 };
}

/** Call once at start. Returns null when the person still has to sign in. */
export async function resumeSession(): Promise<Session | null> {
  const params = new URLSearchParams(location.search);
  if (!params.has("state")) return null;
  const saved = JSON.parse(sessionStorage.getItem("signin") ?? "null") as { verifier: string; state: string; route: string } | null;
  sessionStorage.removeItem("signin");
  history.replaceState(null, "", "/" + (saved?.route ?? ""));
  const code = params.get("code");
  if (!saved || !code || params.get("state") !== saved.state) throw new Error("Sign-in did not finish. Try again.");
  await exchange({ grant_type: "authorization_code", code, redirect_uri: redirectUri(), code_verifier: saved.verifier });
  return session();
}

/** Current access token, refreshed shortly before it expires (realm lifetime is 5 minutes). */
export async function accessToken(): Promise<string> {
  if (tokens && tokens.expiresAt - Date.now() < 20_000 && tokens.refresh) {
    refreshing ??= exchange({ grant_type: "refresh_token", refresh_token: tokens.refresh })
      .catch(() => { tokens = null; })
      .finally(() => { refreshing = null; });
    await refreshing;
  }
  return tokens?.access ?? "";
}

function session(): Session {
  const part = tokens!.access.split(".")[1]!.replace(/-/g, "+").replace(/_/g, "/");
  const claims = JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(part), (c) => c.charCodeAt(0))));
  return { userId: claims.sub, username: claims.preferred_username ?? claims.sub, roles: claims.roles ?? [] };
}

export function signOut(): void {
  const hint = tokens?.id;
  tokens = null;
  location.assign(endpoint("logout") + "?" + new URLSearchParams({
    client_id: clientId, post_logout_redirect_uri: redirectUri(), ...(hint ? { id_token_hint: hint } : {}),
  }));
}
