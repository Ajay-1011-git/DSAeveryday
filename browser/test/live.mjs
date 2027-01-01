// Runs the extension in a real Chromium with a pretend internet: every address leads to a small server here, LeetCode included.
// CHROME="/path/to/Chrome for Testing" node browser/test/live.mjs [folder for screenshots]
import { createHash } from 'node:crypto';
import { spawn, execFileSync } from 'node:child_process';
import https from 'node:https';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { answer, everything } from './firebase.mjs';
import { write, read, place } from '../extension/share.js';
import { FRESH, dayOf, addDays } from '../extension/rules.js';

const shots = process.argv[2], tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'dsa-'));
const extension = tmp + '/extension', wait = ms => new Promise(r => setTimeout(r, ms));
let failed = 0;
const ok = (what, good, more = '') => { if (!good) failed++; console.log(good ? 'ok  ' : 'FAIL', what, good ? '' : more); };

// A copy, so that it can update itself without touching the project
fs.cpSync(path.resolve(import.meta.dirname, '../extension'), extension, { recursive: true });
fs.writeFileSync(extension + '/config.json', JSON.stringify({ key: 'x', db: 'https://test.firebasedatabase.app' }));

// The pretend internet
execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', tmp + '/key', '-out', tmp + '/cert', '-days', '2', '-subj', '/CN=test'], { stdio: 'ignore' });
const fake = { solved: [], signedIn: null, down: false, older: [], files: {} };
const server = https.createServer({ key: fs.readFileSync(tmp + '/key'), cert: fs.readFileSync(tmp + '/cert') }, async (q, r) => {
  const host = q.headers.host;
  if (/googleapis\.com$|firebasedatabase\.app$/.test(host)) { let body = ''; for await (const c of q) body += c; const [code, o] = answer(q.method, q.url, q.headers, body); r.writeHead(code, { 'content-type': 'application/json' }); return r.end(JSON.stringify(o)); }
  if (host === 'api.github.com' && q.url.startsWith('/disk')) {
    const a = new URL(q.url, 'http://x').searchParams, file = a.get('file'), parts = []; for await (const c of q) parts.push(c);
    if (a.get('how') === 'read') return r.end(fs.readFileSync(file));
    if (a.get('how') === 'remove') fs.rmSync(file); else { fs.mkdirSync(path.dirname(file), { recursive: true }); fs.writeFileSync(file, Buffer.concat(parts)); }
    return r.end();
  }
  if (host === 'api.github.com') { const f = fake.files[q.url.split('/').pop()]; r.statusCode = f ? 200 : 404; return r.end(f); }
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
/** Nothing may hang: every call gets 8 seconds. */
const send = (method, params = {}, sessionId) => new Promise((a, b) => { calls.set(++n, [a, b]); setTimeout(() => b(new Error(`${method} took too long: ${params.expression ?? ''}`)), 8_000).unref(); ws.send(JSON.stringify({ id: n, method, params, sessionId })); });
const targets = async () => (await send('Target.getTargets')).targetInfos;
const until = async (f, ms = 3000) => { for (const end = Date.now() + ms; Date.now() < end; await wait(60)) { const v = await f().catch(() => null); if (v) return v; } return null; };
const attach = async id => { const { sessionId: s } = await send('Target.attachToTarget', { targetId: id, flatten: true }); await send('Runtime.enable', {}, s); return s; };
const run = async (s, expression) => { const r = await send('Runtime.evaluate', { expression: `(async()=>(${expression}))()`, awaitPromise: true, returnByValue: true, userGesture: true }, s); if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description); return r.result.value; };
const tab = async url => { const { targetId } = await send('Target.createTarget', { url }); const s = await attach(targetId); return { id: targetId, s, run: x => run(s, x), go: u => send('Page.navigate', { url: u }, s), at: () => run(s, 'location.href'), text: () => run(s, 'document.body.innerText'),
  click: w => run(s, `[...document.querySelectorAll('button,a,label')].find(b=>b.innerText.trim().startsWith(${JSON.stringify(w)})).click()`), close: () => send('Target.closeTarget', { targetId }) }; };
const shot = async (t, file, w = 1440, h = 900) => { if (!shots) return; if (w) { await send('Emulation.setDeviceMetricsOverride', { width: w, height: h, deviceScaleFactor: 2, mobile: false }, t.s); await wait(250); }
  fs.writeFileSync(path.join(shots, file), Buffer.from((await send('Page.captureScreenshot', {}, t.s)).data, 'base64')); };
const fill = (t, id, value) => t.run(`(()=>{const f=document.getElementById('${id}');f.value=${JSON.stringify(value)};f.dispatchEvent(new Event('change'))})()`);
/** Another person, or the phone: talks to the stand-in directly. */
const api = (who, method, p, value, type) => { const [code, o] = answer(method, `/${p}.json?auth=T${who}`, type ? { 'x-http-method-override': type } : {}, JSON.stringify(value)); if (code !== 200) throw new Error(`${p} ${code}`); return o; };
const T = { '.sv': 'timestamp' }, bond = (name, state) => ({ name, state, since: T }), person = () => answer('POST', '/accounts:signUp', {}, '')[1].localId;
const sees = (t, words) => until(async () => (await t.text()).includes(words));
const now = () => Math.floor(Date.now() / 1000);

try {
  const worker = await until(async () => (await targets()).find(t => t.type === 'service_worker' && t.url.endsWith('/worker.js')));
  const w = await attach(worker.targetId), base = new URL('/', worker.url).href.replace(/\/$/, ''), home = worker.url.replace('worker.js', '');
  ok('the setup page opens by itself', await until(async () => (await targets()).find(t => t.url === home + 'app.html')));

  let site = await tab('https://www.instagram.com/');
  ok('nothing is blocked before setup', (await until(site.at))?.startsWith('https://www.instagram.com'));

  // Setup
  fake.signedIn = 'asha'; fake.older = ['contains-duplicate', 'valid-anagram']; fake.solved = [['contains-duplicate', now() - 5 * 86400]];
  const set = await tab(home + 'app.html');
  ok('the username is filled in when signed in to LeetCode', await until(() => set.run(`document.getElementById('username').value==='asha'`)));
  await shot(set, 'setup.png', 1440, 900);
  await fill(set, 'username', 'nobody');
  await set.click('Start blocking');
  ok('a wrong username is caught', await sees(set, 'LeetCode has no user called nobody.'));
  await fill(set, 'username', 'https://leetcode.com/u/asha/');
  await set.click('2'); await set.click('Start blocking');
  ok('a profile link works as a username', await sees(set, 'Solve 2 problems and your sites open.'), await set.text());

  // Blocking
  ok('a site that was already open closes', await until(async () => (await site.at()).startsWith(home + 'blocked.html')), await site.at());
  ok('the page names the site', await sees(site, 'Instagram is locked'), await site.text());
  ok('older solutions are ticked off', await sees(site, 'Two Sum') && await sees(site, '2/150 solved'), await site.text());
  await shot(site, 'blocked.png'); await shot(site, 'blocked-wide.png', 1920, 1080); await shot(set, 'today.png');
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
  await set.run(`location.hash='sites'`); await sees(set, 'ShareChat');
  await set.click('Instagram'); ok('a site cannot be taken off while locked', await sees(set, 'You can take sites off once today’s problems are done.'));
  ok('and stays chosen', await set.run(`document.querySelectorAll('.sites input')[0].checked`));
  await set.click('Netflix'); await wait(300); await site.go('https://www.netflix.com/'); ok('a site can be added while locked', await sees(site, 'Netflix is locked'), await site.at());
  await set.run(`(()=>{document.getElementById('site').value='hdfcbank.com';document.getElementById('site').form.requestSubmit()})()`); ok('a bank cannot be added', await sees(set, 'hdfcbank.com stays open'));
  await shot(set, 'sites.png');
  await set.run(`location.hash='settings'`); await sees(set, 'Problems per day');
  await set.click('1'); ok('a lower goal waits for tomorrow', await sees(set, '2 today, then 1 from tomorrow.'), await set.text());
  await set.click('2');
  await set.run(`(()=>{const h=document.getElementById('hour');h.value=9;h.dispatchEvent(new Event('change'))})()`); ok('the hour cannot move while locked', await sees(set, 'You can make this easier once'));
  await shot(set, 'settings.png');
  await set.run(`location.hash='today'`);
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
  await set.run(`location.hash='sites'`); await sees(set, 'ShareChat');
  await set.click('Instagram'); ok('a site can be taken off now', await until(() => set.run(`!document.querySelectorAll('.sites input')[0].checked`))); await set.click('Instagram'); await wait(300);

  // The next morning
  await later(86400); ok('the next day it is locked again', await until(async () => (await site.at()).includes('blocked.html')), await site.at());
  await run(w, 'Date.now=Date.real,1');

  ok('the browser itself keeps the rules', (await run(w, 'chrome.declarativeNetRequest.getDynamicRules()')).length > 1);

  // Days off without a partner. Today is made unsolved first.
  const undo = () => run(w, `chrome.storage.local.get('state').then(({state})=>chrome.storage.local.set({state:{...state,doneDays:[],credits:[],passUntil:0,breaks:[],last:${now() + 9999}}}))`);
  const kept = await run(w, `chrome.storage.local.get('state')`); await undo();
  await set.run(`chrome.runtime.sendMessage({what:'look'})`); await site.go('https://www.youtube.com/'); await sees(site, 'YouTube is locked');
  await set.run(`location.hash='time-off'`); ok('without a partner, three days can be taken', await sees(set, 'You have 3 of 3 left'), await set.text()); await shot(set, 'alone.png');
  await set.click('Take 2 days'); ok('they open the sites at once', await until(async () => (await site.at()) === 'https://www.youtube.com/'), await site.at()); ok('one is left', await sees(set, 'You have 1 of 3 left') || await sees(set, 'Take care'), await set.text());
  await set.click('I’m ready again'); ok('coming back gives the unused ones back', await sees(set, 'You have 3 of 3 left'), await set.text());
  await set.click('Take 3 days'); await sees(set, 'Take care'); ok('no more than three', (await set.text()).includes('Take 1') === false, await set.text());
  await run(w, `chrome.storage.local.set(${JSON.stringify(kept)})`); await set.run(`chrome.runtime.sendMessage({what:'look'})`);

  // A partner, without a phone
  const today = dayOf(now(), 6), ask = what => set.run(`chrome.runtime.sendMessage(${JSON.stringify(what)})`), priya = person();
  await set.run(`location.hash='partner'`); await sees(set, 'Get a partner code'); await shot(set, 'partner-start.png');
  await fill(set, 'name', 'Asha'); await set.click('Get my code'); ok('a partner code is made', await sees(set, 'Your partner code'), await set.text());
  api(priya, 'PUT', 'codes/PRYAPRYA', priya); api(priya, 'PUT', 'names/' + priya, 'Priya');
  await fill(set, 'their', 'nope'); await set.click('Send request'); ok('a short code is caught', await sees(set, 'A partner code has 8 letters and numbers.'));
  await fill(set, 'their', 'prya-prya'); await set.click('Send request'); ok('their name shows before they accept', await sees(set, 'Waiting for Priya'), await set.text());
  const me = Object.keys(everything().box[priya])[0];
  api(priya, 'POST', '', { [`box/${priya}/${me}`]: bond('Asha', 'friends'), [`box/${me}/${priya}`]: bond('Priya', 'friends') }, 'PATCH');
  await ask({ what: 'sync' }); ok('they accept', await sees(set, 'You approve each other’s days off.')); 
  api(priya, 'PUT', `asks/${me}/${priya}`, { name: 'Priya', days: 3, from: today, taken: 2, at: T });
  await ask({ what: 'sync' }); ok('their request arrives', await sees(set, 'Priya asks for 3 days off')); await shot(set, 'partner.png');
  await set.click('Say yes'); await until(async () => !(await set.text()).includes('asks for')); ok('the answer reaches them', everything().asks[me][priya].answer === 'yes');

  // Days off. Today is done, so a request starts tomorrow. Yesterday's clock is used to make it today.
  await until(async () => (await ask({ what: 'look' })) && true);
  await run(w, `chrome.storage.local.get('state').then(({state})=>chrome.storage.local.set({state:{...state,doneDays:[],credits:[],passUntil:0,last:${now() + 9999}}}))`);
  await ask({ what: 'look' }); await site.go('https://www.youtube.com/'); ok('locked again for the next checks', await sees(site, 'YouTube is locked'));
  await set.run(`location.hash='time-off'`); await sees(set, 'Need a few days off?'); await shot(set, 'time-off.png');
  await set.click('Ask for 1 day'); ok('the first partner can be asked at once', await sees(set, 'Waiting for Priya'), await set.text());
  ok('it stays locked until they answer', (await ask({ what: 'look' })).locked);
  api(priya, 'PUT', `asks/${priya}/${me}/answer`, 'yes'); await ask({ what: 'sync' });
  ok('a yes opens the sites', await until(async () => (await site.at()) === 'https://www.youtube.com/'), await site.at());
  ok('and the page says so', await sees(set, 'Take care')); ok('nothing is left online of the request', !everything().asks?.[priya]);
  await set.click('I’m ready again'); ok('ready again locks', await until(async () => (await site.at()).includes('blocked.html')));

  // A trip
  await set.click('Plan a trip'); await sees(set, 'First day away'); ok('a trip shows its price', (await set.text()).includes('3 days away, so 3 extra problems'), await set.text()); await shot(set, 'trip.png');
  await set.click('Save trip'); ok('a trip is planned', await sees(set, 'Pack for your trip')); await set.click('Cancel trip'); ok('and cancelled', await sees(set, 'Going on a trip'));

  // Leaving, then a phone that has a partner already
  await set.run(`location.hash='partner'`); await sees(set, 'Change partner'); await set.click('Stop using this'); await sees(set, 'Delete and stop'); await set.click('Delete and stop');
  ok('stopping leaves nothing online', await until(async () => !everything().box && !JSON.stringify(everything()).includes(me)), await set.text() + JSON.stringify(everything()));
  await set.run(`location.hash='time-off'`); ok('ending with a partner opens no days the same day', await sees(set, 'You can take days yourself from tomorrow') || await sees(set, 'so you can take days yourself from tomorrow'), await set.text()); await set.run(`location.hash='partner'`);
  const phone = person(), code = 'PHNEPHNE', id = JSON.stringify({ id: phone, refresh: 'R' + phone }), digest = async x => crypto.subtle.digest('SHA-256', new TextEncoder().encode(x));
  api(phone, 'PUT', 'codes/ASHAASHA', phone); api(phone, 'POST', '', { [`box/${phone}/${priya}`]: bond('Priya', 'sent'), [`box/${priya}/${phone}`]: bond('Asha', 'got') }, 'PATCH');
  api(priya, 'POST', '', { [`box/${phone}/${priya}`]: bond('Priya', 'friends'), [`box/${priya}/${phone}`]: bond('Asha', 'friends') }, 'PATCH');
  const mine = { state: { ...FRESH, solved: { 'valid-sudoku': 5 }, last: now(), passes: [today] }, username: 'asha', list: 'neetcode250', goals: { now: 4 }, dayStart: 6, premium: false, friendName: 'Asha', friendCode: 'ASHAASHA', mine: null, refusedBy: null, refusedOn: null, firstPartner: priya, browser: false };
  api(phone, 'PUT', 'shared/' + phone, { rev: 1000, data: write(mine) });
  const iv = crypto.getRandomValues(new Uint8Array(12)), lock = await crypto.subtle.importKey('raw', await digest('key' + code), 'AES-GCM', false, ['encrypt']);
  const sealed = Buffer.concat([iv, Buffer.from(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, lock, new TextEncoder().encode(id)))]).toString('base64'), where = 'links/' + await place(code);
  api(phone, 'PUT', where, { box: sealed, at: T });
  await sees(set, 'Link your phone'); await fill(set, 'link', 'AAAA-AAAA'); await set.click('Link'); await wait(100);
  await set.run(`document.getElementById('link').form.requestSubmit()`); ok('a wrong code is caught', await sees(set, 'That code doesn’t work.'), await set.text());
  await fill(set, 'link', 'phne-phne'); await set.run(`document.getElementById('link').form.requestSubmit()`);
  ok('the phone’s partner is here', await sees(set, 'Change partner') && await sees(set, 'Priya'), await set.text());
  ok('the code is used up', !everything().links);
  const online = () => read(everything().shared[phone].data);
  ok('the phone hears that it’s linked', await until(async () => online().browser));
  await set.run(`location.hash='settings'`); ok('goal and list come from the phone', await sees(set, 'These are the same on your phone.') && await set.run(`document.querySelector('[name="Problems per day"]:checked').parentElement.innerText.trim()`) === '4');
  await ask({ what: 'skip' }); ok('a change here reaches the phone', await until(async () => online().state.skipped.length === 1));
  const change = f => { const o = everything().shared[phone], s = read(o.data); f(s); api(phone, 'PUT', 'shared/' + phone, { rev: o.rev + 1, data: write(s) }); };
  change(s => { s.state.breaks.push({ from: today, to: addDays(today, 1), why: 'CARE', packed: 0 }); }); await site.go('https://www.youtube.com/'); await ask({ what: 'sync' });
  ok('a day off approved on the phone opens the browser', await until(async () => (await site.at()) === 'https://www.youtube.com/'), await site.at());
  change(s => { s.state.breaks = []; s.goals = { now: 2 }; }); await ask({ what: 'premium', on: true }); await ask({ what: 'sync' });
  ok('changes made on both at once are both kept', await until(async () => online().premium && online().goals.now === 2 && !online().state.breaks.length), JSON.stringify(online()).slice(0, 300));
  await set.run(`location.hash='partner'`); await shot(set, 'partner-linked.png');
  api(phone, 'PUT', 'shared/' + phone, null); await ask({ what: 'sync' }); ok('unlinking on the phone unlinks here', await sees(set, 'Get a partner code'), await set.text());

  // Updating itself. Only a person can choose a folder and allow changes to it, so a stand-in for the browser's folder writes the files instead.
  const pack = (version, more = '') => {
    const inside = tmp + '/DSA Everyday Browser', zip = tmp + '/new.zip'; fs.rmSync(inside, { recursive: true, force: true }); fs.rmSync(zip, { force: true }); fs.cpSync(extension, inside, { recursive: true });
    const m = JSON.parse(fs.readFileSync(inside + '/manifest.json')); m.version = version; fs.writeFileSync(inside + '/manifest.json', JSON.stringify(m)); fs.writeFileSync(inside + '/lists/new.txt', 'new ' + version + more);
    execFileSync('zip', ['-qr', zip, 'DSA Everyday Browser'], { cwd: tmp }); return fs.readFileSync(zip);
  };
  const sha = createHash('sha256').update(fake.files['DSA-Everyday-Browser.zip'] = pack('9.9')).digest('hex');
  fake.files['latest-browser.txt'] = `9.9\n${sha}\nSomething new.\n`;
  await ask({ what: 'newest', now: true }); ok('a new version is offered', await sees(set, 'Version 9.9 is ready'), await set.text());
  await set.run(`location.hash='update'`); await sees(set, 'Update now'); await shot(set, 'update.png');
  const install = (latest, dir) => set.run(`import('./update.js').then(u => {
    const disk = (how, name, body) => fetch('https://api.github.com/disk?' + new URLSearchParams({ how, file: ${JSON.stringify(dir)} + '/' + name }), { method: 'POST', body });
    const folder = at => ({ getDirectoryHandle: async n => folder(at + n + '/'), removeEntry: n => disk('remove', at + n), getFileHandle: async n => ({ getFile: () => disk('read', at + n),
      createWritable: async () => { let all; return { write: async d => { all = d; }, close: () => disk('write', at + n, all) }; } }) });
    return u.install(${JSON.stringify(latest)}, async () => folder(''));
  })`);
  const copy = tmp + '/DSA Everyday Browser';
  ok('the wrong folder is refused', (await install({ version: '9.9', sha }, copy)).startsWith('That isn’t the folder')); ok('and left as it was', !fs.existsSync(copy + '/folder-check.txt'));
  ok('a file that doesn’t match is refused', (await install({ version: '9.9', sha: '0'.repeat(64) }, extension)).startsWith('GitHub isn’t handing out')); ok('and nothing is changed', !fs.existsSync(extension + '/lists/new.txt'));
  // Chrome only runs extensions from a folder in developer mode, which everyone who installed this has on.
  const own = await tab('chrome://extensions'); await until(() => own.run('!!chrome.developerPrivate')); await own.run('chrome.developerPrivate.updateProfileConfiguration({ inDeveloperMode: true })');
  const before = await run(w, `chrome.storage.local.get(['username','state'])`);
  install({ version: '9.9', sha }, extension).catch(() => {});
  ok('the new files are in the folder', await until(async () => JSON.parse(fs.readFileSync(extension + '/manifest.json')).version === '9.9' && fs.readFileSync(extension + '/lists/new.txt', 'utf8') === 'new 9.9', 8000));
  const again = await until(async () => { const { targetInfos } = await send('Target.getTargets'); return targetInfos.find(x => x.url.endsWith('/app.html') && x.targetId !== set.id); }, 8000);
  ok('it restarts and opens again', !!again);
  const s2 = again && (await send('Target.attachToTarget', { targetId: again.targetId, flatten: true })).sessionId;
  ok('as the new version, with everything kept', await until(async () => await run(s2, 'chrome.runtime.getManifest().version') === '9.9' && JSON.stringify(await run(s2, `chrome.storage.local.get(['username','state'])`)) === JSON.stringify(before), 5000));
  const fresh = { text: () => run(s2, 'document.body.innerText') }; ok('and says that it worked', await sees(fresh, 'Updated to version 9.9'), await fresh.text().catch(() => ''));
  if (shots) { await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false }, s2); await wait(300); fs.writeFileSync(path.join(shots, 'updated.png'), Buffer.from((await send('Page.captureScreenshot', {}, s2)).data, 'base64')); }
  await run(s2, `[...document.querySelectorAll('button')].find(b => b.innerText === 'OK').click()`); ok('until it is closed', await until(async () => !(await fresh.text()).includes('Updated to version')));

  ok('nothing went wrong in the background', problems.length === 0, problems.join('\n'));
} catch (e) { failed++; console.log('STOPPED', e, problems); } finally { chrome.kill(); server.close(); await wait(400); fs.rmSync(tmp, { recursive: true, force: true, maxRetries: 5 }); }
console.log(failed ? `${failed} WRONG` : 'all as intended');
process.exit(failed ? 1 : 0);
