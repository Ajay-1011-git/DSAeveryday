// The few Firebase calls that partners and a linked phone need. What anyone may read or change is decided by
// firebase/database.rules.json, not here. An account is {id, refresh}, anonymous, with no email or password.

/** Written by zip.sh. Without it, everything works except partners and linking. */
let settings;
const config = async () => settings ??= await fetch('/config.json').then(r => r.json()).catch(() => ({}));
export const on = async () => !!(await config()).db;

/** Firebase understood and said no. */
export class Refused extends Error { constructor(code, why) { super(`${code} ${why}`); Object.assign(this, { code, why }); } }

let pass = { for: null, token: '', until: 0 };
const keep = (id, token, seconds) => (pass = { for: id, token, until: Date.now() + (Number(seconds) - 120) * 1000 });

async function http(method, url, body, headers = { 'Content-Type': 'application/json' }) {
  const r = await fetch(url, { method, body, headers: body === undefined ? {} : headers, signal: AbortSignal.timeout(10_000) });
  const text = await r.text();
  if (!r.ok) throw new Refused(r.status, text);
  return text && JSON.parse(text);
}
const accounts = async what => `https://identitytoolkit.googleapis.com/v1/accounts:${what}?key=${(await config()).key}`;

export async function signUp() {
  const r = await http('POST', await accounts('signUp'), '{"returnSecureToken":true}');
  keep(r.localId, r.idToken, r.expiresIn);
  return { id: r.localId, refresh: r.refreshToken };
}
async function token(a) {
  if (pass.for !== a.id || Date.now() > pass.until) {
    const r = await http('POST', `https://securetoken.googleapis.com/v1/token?key=${(await config()).key}`,
      new URLSearchParams({ grant_type: 'refresh_token', refresh_token: a.refresh }).toString(), { 'Content-Type': 'application/x-www-form-urlencoded' });
    keep(a.id, r.id_token, r.expires_in);
  }
  return pass.token;
}
const at = async (a, path) => `${(await config()).db}/${path}.json?auth=${await token(a)}`;

export const remove = async a => http('POST', await accounts('delete'), JSON.stringify({ idToken: await token(a) }));
export const get = async (a, path) => http('GET', await at(a, path));
export const put = async (a, path, value) => http('PUT', await at(a, path), JSON.stringify(value));
/** Changes several places at once, or none of them if one isn't allowed. A null removes. */
export const change = async (a, values) => http('PATCH', await at(a, ''), JSON.stringify(values));
