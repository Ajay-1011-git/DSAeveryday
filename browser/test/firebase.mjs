// A stand-in for Firebase: anonymous accounts, and a database that follows the project's real rules file.
// Used by live.mjs, and by the app in an emulator: node browser/test/firebase.mjs, then build with -PfirebaseUrl=http://10.0.2.2:8098
import http from 'node:http';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

const { rules } = JSON.parse(fs.readFileSync(new URL('../../firebase/database.rules.json', import.meta.url)));
String.prototype.matches = function (r) { return r.test(this); };
let db = {}, accounts = 0;
export const everything = () => db;

const at = (o, p) => p.reduce((x, k) => x == null ? null : x[k] ?? null, o);
class Snap {
  constructor(root, path) { this.root = root; this.path = path; }
  val() { const v = at(this.root, this.path); return v && typeof v === 'object' && !Object.keys(v).length ? null : v; }
  exists() { return this.val() !== null; }
  child(c) { return new Snap(this.root, [...this.path, ...String(c).split('/')]); }
  parent() { return new Snap(this.root, this.path.slice(0, -1)); }
  hasChildren(a) { return a.every(k => this.child(k).exists()); }
  isString() { return typeof this.val() === 'string'; }
  isNumber() { return typeof this.val() === 'number'; }
}
const run = (rule, env) => typeof rule === 'boolean' ? rule : !!new Function(...Object.keys(env), `return (${rule})`)(...Object.values(env));
const env = (old, neu, path, uid, now, vars) => ({ auth: uid ? { uid } : null, now, root: new Snap(old, []), data: new Snap(old, path), newData: new Snap(neu, path), ...vars });
const step = (node, k, vars) => { if (node[k] !== undefined) return [node[k], vars]; const any = Object.keys(node).find(x => x[0] === '$'); return any ? [node[any], { ...vars, [any]: k }] : [null, vars]; };

/** Reading and writing are allowed by the first rule on the way down that says so. */
function allowed(kind, path, old, neu, uid, now) {
  let node = rules, vars = {};
  for (let i = 0; ; i++) {
    if (node[kind] !== undefined && run(node[kind], env(old, neu, path.slice(0, i), uid, now, vars))) return true;
    if (i === path.length) return false;
    [node, vars] = step(node, path[i], vars);
    if (!node) return false;
  }
}
/** Every rule about what may be stored, along the path and below it. */
function valid(node, path, rest, old, neu, uid, now, vars) {
  const e = env(old, neu, path, uid, now, vars), v = e.newData.val();
  if (v === null) return true;
  if (node['.validate'] !== undefined && !run(node['.validate'], e)) return false;
  return (rest.length ? [rest[0]] : typeof v === 'object' ? Object.keys(v) : []).every(k => { const [next, more] = step(node, k, vars); return !next || valid(next, [...path, k], rest.slice(1), old, neu, uid, now, more); });
}
function put(o, [k, ...rest], v) {
  if (k === undefined) return v;
  const c = { ...o }, r = put(c[k], rest, v);
  if (r == null || typeof r === 'object' && !Object.keys(r).length) delete c[k]; else c[k] = r;
  return c;
}
const filled = (v, now) => v && typeof v === 'object' ? v['.sv'] ? now : Object.fromEntries(Object.entries(v).map(([k, x]) => [k, filled(x, now)])) : v;

/** Answers one request with [status, object]. */
export function answer(method, url, headers, body) {
  const u = new URL(url, 'http://x'), now = Date.now(), name = u.pathname.split('/').pop();
  if (name === 'accounts:signUp') { const id = `user${++accounts}`; return [200, { localId: id, idToken: 'T' + id, refreshToken: 'R' + id, expiresIn: '3600' }]; }
  if (name === 'accounts:delete') return [200, {}];
  if (name === 'token') { const r = new URLSearchParams(body).get('refresh_token'); return r?.startsWith('Ruser') ? [200, { id_token: 'T' + r.slice(1), refresh_token: r, expires_in: '3600' }] : [400, { error: { message: 'INVALID_REFRESH_TOKEN' } }]; }
  const uid = u.searchParams.get('auth')?.slice(1), path = u.pathname.replace(/\.json$/, '').split('/').filter(Boolean), no = [401, { error: 'Permission denied' }];
  if (method === 'GET') return allowed('.read', path, db, db, uid, now) ? [200, at(db, path)] : no;
  const sent = method === 'DELETE' ? null : JSON.parse(body), patch = method === 'PATCH' || headers['x-http-method-override'] === 'PATCH';
  const changes = patch ? Object.entries(sent).map(([k, v]) => [[...path, ...k.split('/')], filled(v, now)]) : [[path, filled(sent, now)]];
  const neu = changes.reduce((o, [p, v]) => put(o, p, v), db);
  if (!changes.every(([p]) => allowed('.write', p, db, neu, uid, now) && valid(rules, [], p, db, neu, uid, now, {}))) return no;
  db = neu;
  return [200, sent];
}

if (process.argv[1] === fileURLToPath(import.meta.url)) http.createServer(async (q, r) => {
  let body = ''; for await (const c of q) body += c;
  const [code, o] = q.url === '/everything' ? [200, db] : answer(q.method, q.url, q.headers, body), text = JSON.stringify(o);
  r.writeHead(code, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(text) }); r.end(text);
}).listen(8098, '127.0.0.1');
