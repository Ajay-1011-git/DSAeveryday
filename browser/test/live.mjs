// Runs the extension in a real Chromium with a pretend internet: every address leads to a small server here, LeetCode included.
// CHROME="/path/to/Chrome for Testing" node browser/test/live.mjs [folder for screenshots]
import { spawn, execFileSync } from 'node:child_process';
import https from 'node:https';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const shots = process.argv[2], tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'dsa-'));
const extension = path.resolve(import.meta.dirname, '../extension'), wait = ms => new Promise(r => setTimeout(r, ms));
let failed = 0;
const ok = (what, good, more = '') => { if (!good) failed++; console.log(good ? 'ok  ' : 'FAIL', what, good ? '' : more); };

// The pretend internet
execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', tmp + '/key', '-out', tmp + '/cert', '-days', '2', '-subj', '/CN=test'], { stdio: 'ignore' });
const fake = { solved: [], signedIn: null, down: false, older: [], cookies: [] };
const server = https.createServer({ key: fs.readFileSync(tmp + '/key'), cert: fs.readFileSync(tmp + '/cert') }, async (q, r) => {
  if (q.headers.host !== 'leetcode.com' || !q.url.startsWith('/graphql')) { r.setHeader('content-type', 'text/html'); return r.end(`<title>${q.headers.host}</title><h1>${q.headers.host}${q.url}`); }
  if (fake.down) { r.statusCode = 503; return r.end(); }
  let body = ''; for await (const c of q) body += c;
  r.setHeader('content-type', 'application/json');
  if (q.method === 'GET') return r.end(JSON.stringify({ data: { userStatus: { username: fake.signedIn ?? '', isSignedIn: !!fake.signedIn }, questionList: { data: fake.signedIn ? fake.older.map(titleSlug => ({ titleSlug })) : [] } } }));
  const u = JSON.parse(body).variables.u;
  r.end(JSON.stringify(u === 'nobody' ? { errors: [{ message: 'That user does not exist.' }], data: { matchedUser: null, recentAcSubmissionList: [] } }
    : { data: { matchedUser: { username: u }, recentAcSubmissionList: fake.solved.map(([titleSlug, t]) => ({ title: titleSlug, titleSlug, timestamp: `${t}` })) } }));
});
await new Promise(r => server.listen(0, r));

// The browser
const chrome = spawn(process.env.CHROME, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${tmp}/profile`, `--load-extension=${extension}`, '--no-first-run', '--window-size=1440,900',
  '--ignore-certificate-errors', `--host-resolver-rules=MAP * 127.0.0.1:${server.address().port}`, '--disable-background-networking', '--disable-component-update', 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] });
const address = await new Promise(r => { let s = ''; chrome.stderr.on('data', d => { s += d; const m = s.match(/ws:\S+/); if (m) r(m[0]); }); });
const ws = new WebSocket(address); await new Promise(r => ws.onopen = r);
let n = 0; const calls = new Map(), problems = [];
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id) { const [a, b] = calls.get(m.id); m.error ? b(new Error(m.error.message)) : a(m.result); }
  else if (m.method === 'Runtime.exceptionThrown') problems.push(m.params.exceptionDetails.exception?.description ?? m.params.exceptionDetails.text);
  else if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'warning') problems.push(m.params.args.map(a => a.description ?? a.value).join(' ')); };
const send = (method, params = {}, sessionId) => new Promise((a, b) => { calls.set(++n, [a, b]); ws.send(JSON.stringify({ id: n, method, params, sessionId })); });
const targets = async () => (await send('Target.getTargets')).targetInfos;
const until = async (f, ms = 3000) => { for (const end = Date.now() + ms; Date.now() < end; await wait(60)) { const v = await f().catch(() => null); if (v) return v; } return null; };
const attach = async id => { const { sessionId: s } = await send('Target.attachToTarget', { targetId: id, flatten: true }); await send('Runtime.enable', {}, s); return s; };
const run = async (s, expression) => { const r = await send('Runtime.evaluate', { expression: `(async()=>(${expression}))()`, awaitPromise: true, returnByValue: true, userGesture: true }, s); if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description); return r.result.value; };
const tab = async url => { const { targetId } = await send('Target.createTarget', { url }); const s = await attach(targetId); return { id: targetId, s, run: x => run(s, x), go: u => send('Page.navigate', { url: u }, s), at: () => run(s, 'location.href'), text: () => run(s, 'document.body.innerText'),
  click: w => run(s, `[...document.querySelectorAll('button,a,label')].find(b=>b.innerText.trim().startsWith(${JSON.stringify(w)})).click()`), close: () => send('Target.closeTarget', { targetId }) }; };
const shot = async (t, file, w = 1440, h = 900) => { if (!shots) return; if (w) { await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 2, mobile: false }, t.s); await wait(250); }
  fs.writeFileSync(path.join(shots, file), Buffer.from((await send('Page.captureScreenshot', {}, t.s)).data, 'base64')); };
const sees = (t, words) => until(async () => (await t.text()).includes(words));
const now = () => Math.floor(Date.now() / 1000);

try {
  const worker = await until(async () => (await targets()).find(t => t.type === 'service_worker' && t.url.endsWith('/worker.js')));
  const w = await attach(worker.targetId), base = new URL('/', worker.url).href.replace(/\/$/, ''), home = worker.url.replace('worker.js', '');
  ok('the setup page opens by itself', await until(async () => (await targets()).find(t => t.url === home + 'settings.html')));

  let site = await tab('https://www.instagram.com/');
  ok('nothing is blocked before setup', (await until(site.at))?.startsWith('https://www.instagram.com'));

  // Setup
  fake.signedIn = 'asha'; fake.older = ['contains-duplicate', 'valid-anagram']; fake.solved = [['contains-duplicate', now() - 5 * 86400]];
  const set = await tab(home + 'settings.html');
  ok('the username is filled in when signed in to LeetCode', await until(() => set.run(`document.getElementById('username').value==='asha'`)));
  await shot(set, 'setup.png', 1280, 1500);
  await set.run(`(()=>{const f=document.getElementById('username');f.value='nobody';f.dispatchEvent(new Event('input'))})()`);
  await set.click('Start blocking');
  ok('a wrong username is caught', await sees(set, 'LeetCode has no user called nobody.'));
  await set.run(`(()=>{const f=document.getElementById('username');f.value='https://leetcode.com/u/asha/';f.dispatchEvent(new Event('input'))})()`);
  await set.click('2'); await set.click('Start blocking');
  ok('a profile link works as a username', await sees(set, 'Solve 2 problems and your sites open.'), await set.text());

  // Blocking
  ok('a site that was already open closes', await until(async () => (await site.at()).startsWith(home + 'blocked.html')), await site.at());
  ok('the page names the site', await sees(site, 'Instagram is locked'), await site.text());
  ok('older solutions are ticked off', await sees(site, 'Two Sum') && await sees(site, '2/150 solved'), await site.text());
  await shot(site, 'blocked.png');
  await site.go('https://www.youtube.com/watch?v=abc'); ok('YouTube is blocked', await sees(site, 'YouTube is locked'), await site.at());
  await site.go('https://twitter.com/home'); ok('the old Twitter address too', await sees(site, 'X is locked'));
  await site.go('http://reddit.com/r/all'); ok('and without https', await sees(site, 'Reddit is locked'), await site.at());
  for (const u of ['https://www.facebook.com/messages/t/5', 'https://www.facebook.com/v19.0/dialog/oauth?client_id=1', 'https://accounts.youtube.com/accounts/SetSID', 'https://x.com/i/oauth2/authorize?a=1', 'https://leetcode.com/problems/two-sum/', 'https://mail.google.com/']) {
    await site.go(u); await wait(350); ok('stays open: ' + u, (await site.at()) === u, await site.at());
  }
  await site.go('https://www.facebook.com/messages/t/5'); await wait(300); await site.run(`history.pushState({},'','/reel/1')`);
  ok('moving on inside a site is noticed', await sees(site, 'Facebook is locked'), await site.at());
  await site.go(home + 'blocked.html#https://evil.example/'); ok('a link with another address is not followed', await sees(site, 'This site is locked'));
  const framed = await tab('https://neetcode.io/'); await sees(framed, 'neetcode.io'); await framed.run(`(()=>{const f=document.createElement('iframe');f.src='https://www.youtube.com/embed/abc';document.body.append(f)})()`);
  ok('a YouTube video inside NeetCode plays', await until(async () => (await send('Page.getFrameTree', {}, framed.s)).frameTree.childFrames?.[0]?.frame.url.includes('youtube.com/embed') || (await targets()).some(t => t.type === 'iframe' && t.url.includes('youtube.com/embed'))));

  // Rules while locked
  await set.click('Instagram'); ok('a site cannot be taken off while locked', await sees(set, 'You can take sites off once today’s problems are done.'));
  ok('and stays chosen', await set.run(`document.querySelectorAll('.sites input')[0].checked`));
  await set.click('Netflix'); await wait(300); await site.go('https://www.netflix.com/'); ok('a site can be added while locked', await sees(site, 'Netflix is locked'), await site.at());
  await set.run(`(()=>{document.getElementById('site').value='hdfcbank.com';document.getElementById('site').form.requestSubmit()})()`); ok('a bank cannot be added', await sees(set, 'hdfcbank.com stays open'));
  await set.click('1'); ok('a lower goal waits for tomorrow', await sees(set, '2 today, then 1 from tomorrow.'), await set.text());
  await set.click('2');
  await set.run(`(()=>{const h=document.getElementById('hour');h.value=9;h.dispatchEvent(new Event('change'))})()`); ok('the hour cannot move while locked', await sees(set, 'You can make this easier once'));
  await shot(set, 'settings.png', 1280, 1700);
  await site.go('https://www.instagram.com/p/1'); await sees(site, 'Instagram is locked');
  await site.click('Skip'); ok('skipping suggests the next one', await sees(site, 'Group Anagrams'), await site.text());

  // Solving
  fake.down = true; await site.click('I solved it'); ok('says when LeetCode can’t be reached', await sees(site, 'Couldn’t reach LeetCode')); fake.down = false;
  fake.solved.unshift(['climbing-stairs-x', now() - 60]); await site.click('I solved it'); ok('explains a problem that isn’t on the list', await sees(site, 'isn’t in the NeetCode 150'), await site.text());
  fake.solved.unshift(['two-sum', now() - 30]); await site.click('I solved it'); ok('the first of two is not enough', await sees(site, '1 counted today. 1 more to go.'), await site.text());
  ok('the icon shows what’s left', await run(w, 'chrome.action.getBadgeText({})') === '1');
  const pop = await tab(home + 'popup.html'); await sees(pop, 'Locked'); await shot(pop, 'popup.png', 340, 460); await pop.close();

  // The emergency pass
  await site.click('Emergency pass'); ok('a pass opens the site', await until(async () => (await site.at()) === 'https://www.instagram.com/p/1'), await site.at());
  const later = s => run(w, `(Date.real??=Date.now,Date.now=()=>Date.real()+${s * 1000},chrome.alarms.onAlarm.dispatch({name:'change'}),1)`);
  await later(15 * 60 + 2); ok('and it closes again after 15 minutes', await until(async () => (await site.at()).includes('blocked.html')), await site.at());
  // The pass would be running again if the clock went back, so it stays 15 minutes ahead.
  await site.go('https://www.instagram.com/p/1'); await sees(site, 'Instagram is locked'); await wait(600);
  fake.solved.unshift(['group-anagrams', now() + 15 * 60]); await send('Target.activateTarget', { targetId: site.id });
  ok('coming back to the page checks by itself, and the quilt turns green', await sees(site, 'Solved. Your sites are open for today.')); await wait(300); await shot(site, 'unlocked.png', 0);
  ok('the second one opens the site', await until(async () => (await site.at()) === 'https://www.instagram.com/p/1'), await site.at());
  ok('no number on the icon', await run(w, 'chrome.action.getBadgeText({})') === '');
  ok('settings say so', await sees(set, 'Unlocked'));
  await set.click('Instagram'); ok('a site can be taken off now', await until(() => set.run(`!document.querySelectorAll('.sites input')[0].checked`))); await set.click('Instagram'); await wait(300);

  // The next morning
  await later(86400); ok('the next day it is locked again', await until(async () => (await site.at()).includes('blocked.html')), await site.at());
  await run(w, 'Date.now=Date.real,1');

  // After a restart of the extension's background part
  ok('the browser itself keeps the rules', (await run(w, 'chrome.declarativeNetRequest.getDynamicRules()')).length > 1);
  ok('nothing went wrong in the background', problems.length === 0, problems.join('\n'));
} catch (e) { failed++; console.log('STOPPED', e, problems); } finally { chrome.kill(); server.close(); await wait(400); fs.rmSync(tmp, { recursive: true, force: true, maxRetries: 5 }); }
console.log(failed ? `${failed} WRONG` : 'all as intended');
process.exit(failed ? 1 : 0);
