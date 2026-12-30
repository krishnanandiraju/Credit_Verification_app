// Borrower page. Signs in with OIDC (authorization code + PKCE). The token stays in memory only,
// so a reload signs in again through the identity provider's own session.
const $ = (id) => document.getElementById(id);
const API = '/api/v1/me/';
const PAGE = location.origin + '/my-report/';
let config;
let token;
let idToken;
let noticeVersion;
let pendingId;

const show = (id, on) => { $(id).hidden = !on; };
function say(text) {
  $('message').textContent = text || '';
  show('message', !!text);
}

const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
const random = () => b64url(crypto.getRandomValues(new Uint8Array(32)));
const oidc = (path) => `${config.issuer}/protocol/openid-connect/${path}`;

async function signIn() {
  const verifier = random();
  const state = random();
  sessionStorage.setItem('pkce', JSON.stringify({ verifier, state }));
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
  location.assign(oidc('auth') + '?' + new URLSearchParams({
    client_id: config.clientId, redirect_uri: PAGE, response_type: 'code', scope: 'openid', state,
    code_challenge: b64url(new Uint8Array(digest)), code_challenge_method: 'S256',
  }));
}

/** Finishes a sign-in redirect, if this load is one. */
async function completeSignIn() {
  const q = new URLSearchParams(location.search);
  if (!q.has('state')) return;
  const saved = JSON.parse(sessionStorage.getItem('pkce') || '{}');
  sessionStorage.removeItem('pkce');
  history.replaceState(null, '', PAGE);
  if (!q.has('code') || q.get('state') !== saved.state) throw new Error('Sign-in did not finish. Try again.');
  const res = await fetch(oidc('token'), {
    method: 'POST',
    body: new URLSearchParams({
      grant_type: 'authorization_code', client_id: config.clientId, redirect_uri: PAGE, code: q.get('code'), code_verifier: saved.verifier,
    }),
  });
  if (!res.ok) throw new Error('Sign-in did not finish. Try again.');
  ({ access_token: token, id_token: idToken } = await res.json());
}

async function api(path, method = 'GET', body) {
  const res = await fetch(API + path, {
    method,
    headers: { Authorization: 'Bearer ' + token, ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
  if (res.status === 401) {
    token = null;
    render();
    throw new Error('You have been signed out. Sign in again.');
  }
  if (!res.ok) {
    const problem = await res.json().catch(() => ({}));
    if (problem.code === 'INVALID_REQUEST') throw new Error('Check the details you entered.');
    throw new Error(problem.code && problem.code !== 'INTERNAL' && problem.detail
      ? problem.detail[0].toUpperCase() + problem.detail.slice(1) + '.' : 'Something went wrong. Try again.');
  }
  return res;
}

const date = (iso) => new Date(iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });

function element(tag, text, className) {
  const e = document.createElement(tag);
  e.textContent = text;
  if (className) e.className = className;
  return e;
}

function button(text, className, action) {
  const b = element('button', text, className);
  b.addEventListener('click', () => run(b, action));
  return b;
}

/** Runs an action with its button disabled and any error shown. */
async function run(b, action) {
  say('');
  b.disabled = true;
  try {
    await action();
  } catch (e) {
    say(e instanceof TypeError ? 'No connection. Check your internet and try again.' : e.message);
  } finally {
    b.disabled = false;
  }
}

async function download(id) {
  const url = URL.createObjectURL(await (await api(`credit-reports/${id}/pdf`)).blob());
  const a = document.createElement('a');
  a.href = url;
  a.download = 'my-credit-report.pdf';
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

async function remove(id) {
  await api(`credit-reports/${id}`, 'DELETE');
  await loadReports();
}

/** Deleting needs a second press, because it cannot be undone. */
function deleteButton(id) {
  let armed = false;
  const b = button('Delete', 'quiet', async () => {
    if (armed) return remove(id);
    armed = true;
    b.textContent = 'Delete for good?';
  });
  return b;
}

async function loadReports() {
  const all = await (await api('credit-reports')).json();
  const ready = all.filter((r) => r.status === 'READY');
  $('report-list').replaceChildren(...ready.map((r) => {
    const li = document.createElement('li');
    li.append(element('p', `Fetched on ${date(r.fetchedAt)}`));
    if (r.sampleData) li.append(element('p', 'Sample data, not a real report', 'sample'));
    li.append(element('p', `Our copy is deleted on ${date(r.expiresAt)}.`, 'detail'),
      button('Download PDF', '', () => download(r.id)), deleteButton(r.id));
    return li;
  }));
  show('reports', ready.length > 0);
  // Keep a half-finished request going after a reload.
  const waiting = all.find((r) => r.status === 'OTP_SENT');
  pendingId = waiting?.id;
  render();
}

function render() {
  show('signed-out', !token && config?.enabled);
  show('sign-out', !!token);
  show('request', !!token && !!noticeVersion && !pendingId);
  show('otp', !!token && !!pendingId);
  if (!token) show('reports', false);
}

$('sign-in').addEventListener('click', (e) => run(e.target, signIn));
$('sign-out').addEventListener('click', () => {
  location.assign(oidc('logout') + '?' + new URLSearchParams({ id_token_hint: idToken, post_logout_redirect_uri: PAGE }));
});

$('request').addEventListener('submit', (e) => {
  e.preventDefault();
  const form = e.target;
  run(form.querySelector('button'), async () => {
    const f = new FormData(form);
    const r = await (await api('credit-reports', 'POST', {
      fullName: f.get('fullName'), dateOfBirth: f.get('dateOfBirth'), pan: f.get('pan'), mobile: f.get('mobile'),
      noticeVersion, consent: f.get('consent') === 'on',
    })).json();
    if (r.status !== 'OTP_SENT') throw new Error(r.message || 'Something went wrong. Try again.');
    form.reset();
    pendingId = r.id;
    render();
    $('otp').elements.otp.focus();
  });
});

$('otp').addEventListener('submit', (e) => {
  e.preventDefault();
  const form = e.target;
  run(form.querySelector('button'), async () => {
    const otp = form.elements.otp.value;
    form.reset();
    let r;
    try {
      r = await (await api(`credit-reports/${pendingId}/verify`, 'POST', { otp })).json();
    } catch (err) {
      if (token) await loadReports(); // the request may have expired
      throw err;
    }
    if (r.status === 'OTP_SENT') throw new Error(`That OTP is not correct. Tries left: ${r.otpAttemptsLeft}.`);
    await loadReports();
    if (r.status !== 'READY') throw new Error(r.message || 'Something went wrong. Try again.');
  });
});
$('cancel-otp').addEventListener('click', (e) => run(e.target, () => remove(pendingId)));

try {
  config = await (await fetch('config')).json();
  if (!config.enabled) {
    say('Fetching a report here is not switched on yet. You can still get it from the bureaus below.');
  } else {
    await completeSignIn();
    if (token) {
      const notice = await (await api('credit-report-notice')).json();
      $('notice').textContent = notice.text;
      if (notice.available) noticeVersion = notice.version;
      else say('No credit bureau is connected yet. You can still get your report from the bureaus below.');
      await loadReports();
    }
  }
} catch (e) {
  say(e instanceof TypeError ? 'No connection. Check your internet and try again.' : e.message);
}
render();
