// What is on each page. `draw` draws the page again.
import { ask, now, LISTS } from './store.js';
import { ALONE, Goal, addDays, length, LONGEST_TRIP } from './rules.js';
import { SITES, name, readSite } from './sites.js';
import { showCode } from './share.js';
import { canUpdate, install, DOWNLOAD } from './update.js';
import { el, text, button, problem, problemUrl, passButton, passes, toSolve, tripCard, sure, short, clock, time, dayCount, plural } from './ui.js';

const APP = 'https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday.apk';
const ABOUT = { neetcode150: 'The core interview patterns', neetcode250: 'The same 150, plus 100 more' };
/** What didn't work, said next to the thing itself. */
let errors = {};
export const forget = () => { errors = {}; };
/** What is chosen during setup, before anything is saved. */
export const draft = {};

const error = key => el('p', { className: 'error small', role: 'alert', id: 'error-' + key }, errors[key] ?? '');
const header = (title, about) => el('header', {}, el('h1', {}, title), about && text('mist', about));
const card = (title, about, ...rest) => el('section', { className: 'card' }, el('h2', {}, title), about && text('ash', about), ...rest);
const input = (id, props) => el('input', { type: 'text', id, autocomplete: 'off', spellcheck: false, ...props });
const form = (go, ...inside) => el('form', { onsubmit: e => { e.preventDefault(); go(e.submitter ?? e.target.querySelector('button')); } }, ...inside);

/** Does something, showing that it's busy and what went wrong. */
const act = (draw, key, what, more) => async e => {
  const b = e?.currentTarget ?? e;
  if (b instanceof HTMLButtonElement) b.disabled = true;
  errors[key] = (await ask(what, typeof more === 'function' ? more() : more)).error ?? '';
  draw();
  return !errors[key];
};

const choices = (group, all, chosen, pick, extra = '') => el('div', { className: 'options ' + extra, role: 'radiogroup', ariaLabel: group, style: `--n:${all.length}` }, all.map(([value, title, about]) =>
  el('label', {}, el('input', { type: 'radio', name: group, checked: value === chosen, onchange: () => pick(value) }), el('span', {}, title, about && el('small', {}, about)))));

// Today

let checked = '';
export function today(d, draw) {
  const t = now(), { rules, state } = d, left = rules.leftToday(state, t), next = rules.next(state), streak = rules.streak(state, t), trip = rules.trip(state);
  const waiting = [...d.asks, ...d.friends.filter(f => f.bond === 'got')], [solve, why] = toSolve(d, left), n = rules.passesLeft(state, t);
  const [title, sub] = d.off ? [d.off.why === 'CARE' ? 'Take care' : 'Away', `Nothing to solve until ${short(addDays(d.off.to, 1))}. Your sites are open.`]
    : !left ? ['Unlocked', `Your sites stay open until ${clock(d.dayStart)}.`]
    : rules.onPass(state, t) ? ['On a pass', `Your sites lock again at ${time(state.passUntil)}. ${left} still to solve today.`]
    : ['Locked', `${solve} and your sites open.${why}`];
  return [
    waiting.length > 0 && el('section', { className: 'card offer' }, el('h2', {}, waiting.length === 1 ? `${waiting[0].name} is waiting for your answer` : `${waiting.length} requests are waiting for your answer`), el('a', { className: 'button main', href: '#partner' }, 'Answer')),
    el('h1', {}, title), text('mist', sub),
    problem(d, true),
    el('div', { className: 'keys' },
      next && el('a', { className: 'button' + (left ? ' main' : ''), href: problemUrl(next), target: '_blank' }, left ? 'Solve it on LeetCode' : 'Open on LeetCode'),
      left > 0 && button('I solved it, check again', async e => { e.target.disabled = true; e.target.textContent = 'Checking LeetCode…'; const r = await ask('check'); checked = r.message ?? r.error ?? ''; draw(); }),
      d.locked && passButton(d)),
    left > 0 && el('p', { id: 'status', role: 'status' }, checked),
    trip && (trip.to >= rules.day(t) || rules.owed(state) > 0) && tripCard(d),
    el('div', { className: 'facts' }, ...[[rules.problems.filter(p => p.slug in state.solved).length, `of ${rules.problems.length} solved`], [streak, 'day streak'], [n, n === 1 ? 'pass left this week' : 'passes left this week']].map(([big, small]) => el('div', {}, el('b', {}, `${big}`), el('span', {}, small)))),
  ].flat();
}

// Partner

const linkForm = (d, draw, about, sites) => card('Link your phone', about,
  form(b => act(draw, 'link', 'link', () => ({ code: document.getElementById('link').value, sites: sites?.() }))(b), input('link', { placeholder: 'Code from your phone', ariaLabel: 'Code from your phone' }), el('button', {}, 'Link')), error('link'));
const WHERE = 'In the Android app, open Browser in the settings and get a code. Your partner, days off, trips, passes, goal and progress are then the same on both.';

export function partner(d, draw) {
  const go = (key, what, more) => act(draw, key, what, more);
  if (!d.friendCode) return [
    header('Partner', 'When you need a few days off, your partner decides. When they need some, you do.'),
    el('div', { className: 'columns' },
      !d.browser && linkForm(d, draw, 'Already have a partner in the Android app? Link it and they’re here too. ' + WHERE),
      card('Get a partner code', 'Enter the name your partner knows you by. It’s kept online with your requests. No email or password needed.',
        form(b => { if (!document.getElementById('name').value.trim()) return; go('join', 'join', () => ({ name: document.getElementById('name').value.trim() }))(b); }, input('name', { value: d.friendName, maxLength: 24, placeholder: 'Your name', ariaLabel: 'Your name' }), el('button', {}, 'Get my code')), error('join')))];

  const t = now(), today = d.rules.day(t), all = d.friends.filter(f => f.bond === 'friends'), mine = all.length === 1 ? all[0] : null, sent = d.friends.find(f => f.bond === 'sent');
  const later = mine && mine.id !== d.firstPartner && d.rules.day(mine.since / 1000) >= today;
  const asks = d.asks.map(a => el('section', { className: 'card' }, el('h2', {}, `${a.name} asks for ${dayCount(a.days)} off`),
    text('ash', (a.days === 1 ? `${short(a.from)}. ` : `${short(a.from)} to ${short(addDays(a.from, a.days - 1))}. `) + (a.taken ? `They’ve already had ${dayCount(a.taken)} in the last 30.` : 'None in the last 30 days.') + ' A yes opens what they’ve blocked without solving. If you’re not sure, call them.'),
    el('div', { className: 'keys' }, button('Say yes', go('asks', 'answer', { id: a.id, yes: true }), true), button('Say no', go('asks', 'answer', { id: a.id, yes: false })))));
  const requests = d.friends.filter(f => f.bond === 'got').map(f => card(`${f.name} wants to be your partner`, all.length > 1 ? 'Choose one partner first.' : mine ? `You already have ${mine.name}. Each person can have one partner.` : 'You’d approve each other’s days off. Each person can have one partner.',
    el('div', { className: 'keys' }, !all.length && button('Accept', go('asks', 'accept', { id: f.id }), true), button('Decline', go('asks', 'remove', { ids: [f.id] })))));
  const left = all.length > 1 ? card('Choose one partner', 'Each person now has one partner. Nobody can approve your days off until you choose.', el('div', { className: 'keys' }, all.map(f => button(f.name, async e => {
      const rest = all.filter(x => x !== f), b = e.currentTarget;
      if (await sure(`Keep ${f.name}?`, `${rest.map(x => x.name).join(' and ')} will be removed and told.`, `Yes, ${f.name}`, 'Not yet')) go('partner', 'remove', { ids: rest.map(x => x.id) })(b);
    }))), error('partner'))
    : mine ? el('section', { className: 'card' }, text('ash', 'Your partner'), text('name', mine.name), text('ash', later ? 'They can approve your days off from tomorrow. You can already approve theirs.' : 'You approve each other’s days off.'),
      el('div', { className: 'keys' }, el('a', { className: 'button' + (asks.length ? '' : ' main'), href: '#time-off' }, 'Ask for days off'), button('Change partner', async e => {
        const b = e.currentTarget;
        if (await sure(`End with ${mine.name}?`, 'You’ll no longer approve each other’s days off. A new partner can approve yours from the day after they join.', 'End partnership', `Keep ${mine.name}`)) go('partner', 'remove', { ids: [mine.id] })(b);
      })), error('partner'))
    : sent ? card(`Waiting for ${sent.name}`, 'They have to accept before you’re partners.', el('div', { className: 'keys' }, button('Take back request', go('partner', 'remove', { ids: [sent.id] }))), error('partner'))
    : card('Enter their code', 'It’s on their Partner page. They accept, and then you’re partners.', form(b => go('partner', 'add', () => ({ code: document.getElementById('their').value }))(b), input('their', { placeholder: 'ABCD-2345', ariaLabel: 'Their partner code' }), el('button', {}, 'Send request')), error('partner'));
  const code = !all.length && el('section', { className: 'card' }, text('ash', 'Your partner code'), text('code', showCode(d.friendCode)), text('ash', 'Send it to someone who’ll look out for you.'),
    el('div', { className: 'keys' }, button('Copy an invitation', async e => {
      const b = e.currentTarget;
      await navigator.clipboard.writeText(`Be my partner on DSA Everyday, so we can approve each other's days off. My partner code is ${showCode(d.friendCode)}\n\nThe app: ${APP}`);
      b.textContent = 'Copied';
    })));
  const news = [...asks, ...requests];
  return [header('Partner', 'You approve each other’s days off.'),
    error('asks'),
    el('div', { className: 'columns' }, left, news.length === 1 ? news[0] : news.length ? el('div', { className: 'stack' }, news) : code || card('Nothing to answer', `Requests from ${mine?.name ?? 'your partner'} appear here, in a notification${d.browser ? ' and on your phone' : ''}.`)),
    news.length > 0 && code && el('div', { className: 'columns', style: 'margin-top:16px' }, code),
    el('div', { className: 'after' }, text('ash small', `Your partner sees you as ${d.friendName}, the days off you ask for, and how many you’ve had in the last 30 days. Your problems and blocked sites stay private.`),
      button('Stop using this', async e => { const b = e.currentTarget; if (await sure('Stop using this?', `This deletes your name, code, partner and requests online${d.browser ? ', on your phone too' : ''}, and can’t be undone. Without a partner you can take ${ALONE} days off in any 30, from tomorrow if you have one now.`, 'Delete and stop')) go('leave', 'leave')(b); })), error('leave')];
}

// Time off

let planning = false;
export function timeOff(d, draw) {
  const t = now(), { rules, state } = d, today = rules.day(t), go = (key, what, more) => act(draw, key, what, more), care = d.off?.why === 'CARE' ? d.off : null;
  const friends = d.friends.filter(f => f.bond === 'friends'), p = friends.length === 1 ? friends[0] : null;
  const able = p && (p.id === d.firstPartner || rules.day(p.since / 1000) < today) && (d.refusedOn !== today || p.id === d.refusedBy) ? p : null;
  const alone = !friends.length, left = rules.aloneLeft(state, t), allowed = alone && d.refusedOn !== today;
  const buttons = (label, all, what) => all.map(n => button(label + dayCount(n), go('care', what, { days: n })));
  const askFor = able ? [text('ash small', `${d.refusedOn === today ? `${able.name} said no today. You can explain and ask again. ` : ''}Days start on ${short(rules.careFrom(state, t))}. ${able.name} also sees how many you’ve had in the last 30.`),
      el('div', { className: 'keys three' }, buttons('Ask for ', [1, 3, 5], 'askDays'))]
    : alone ? [text('ash small', !allowed ? 'You had a partner today, so you can take days yourself from tomorrow.' : left ? `Days start on ${short(rules.careFrom(state, t))}. You have ${left} of ${ALONE} left. Come back early and you keep the rest.` : `You’ve taken your ${ALONE} days for now.`),
      el('div', { className: 'keys three' }, allowed && buttons('Take ', Array.from({ length: left }, (_, i) => i + 1), 'takeDays'), (!allowed || !left) && el('a', { className: 'button', href: '#partner' }, 'Add a partner'))]
    : [text('ash small', p ? `${p.name} can approve from tomorrow.` : ''), el('div', { className: 'keys' }, el('a', { className: 'button', href: '#partner' }, p ? 'See partner' : 'Choose your partner'))];
  const first = d.mine ? card(`Waiting for ${d.mine.name}`, `You asked for ${d.mine.days === 1 ? short(d.mine.from) : `${short(d.mine.from)} to ${short(addDays(d.mine.from, d.mine.days - 1))}`}. ${care ? `Your days off go on until ${short(addDays(care.to, 1))}.` : 'Until they say yes, the day counts as usual.'} A late yes still covers it and saves your streak.`,
      el('div', { className: 'keys' }, button('Take back request', go('care', 'cancelAsk'))), error('care'))
    : care ? card('Take care', `Nothing to solve until ${short(addDays(care.to, 1))}. That day asks for one problem.`, rules.canAskCare(state, t) && askFor, el('div', { className: 'keys' }, button('I’m ready again', go('care', 'endBreak'))), error('care'))
    : card('Need a few days off?', alone ? `When you’re unwell or needed at home, you can take up to ${ALONE} days in any 30. Your sites open and there’s nothing to make up. The first day back asks for one problem. A partner can approve more.`
      : 'Your partner decides. If they say yes, your sites open and there’s nothing to make up. The first day back asks for one problem.', ...askFor, error('care'));

  const trip = rules.trip(state), fresh = !trip || rules.canPlanTrip(state, t) && trip.from <= today, tomorrow = addDays(today, 1);
  const [from, to] = fresh ? [tomorrow, addDays(today, 3)] : [trip.from, trip.to];
  const plan = () => {
    const a = el('input', { type: 'date', id: 'from', value: from, min: tomorrow, max: addDays(today, 181), required: true }), b = el('input', { type: 'date', id: 'to', value: to, required: true }), cost = text('ash small');
    const show = () => { b.min = a.value; b.max = addDays(a.value, LONGEST_TRIP - 1); if (b.value < b.min) b.value = b.min; if (b.value > b.max) b.value = b.max; const n = length({ from: a.value, to: b.value }); cost.textContent = `${dayCount(n)} away, so ${plural(n, 'extra problem')}, before or after.`; };
    a.onchange = b.onchange = () => a.value && b.value && show();
    show();
    return form(b2 => { planning = false; act(draw, 'trip', 'planTrip', () => ({ from: a.value, to: b.value }))(b2); }, el('div', { className: 'dates' }, el('label', {}, 'First day away', a), el('label', {}, 'Last day away', b)), cost, el('div', { className: 'keys', style: 'flex:1 1 100%;margin-top:8px' }, el('button', { className: 'main' }, 'Save trip'), button('Not now', () => { planning = false; draw(); })));
  };
  const open = () => { planning = true; draw(); };
  const second = fresh ? card('Going on a trip', 'Your sites stay open while you’re away. Each day costs one extra problem. Solve them before you leave, or make them up after.', planning ? plan() : el('div', { className: 'keys' }, button('Plan a trip', open)))
    : tripCard(d, trip.from > today ? planning ? plan() : el('div', { className: 'keys' }, button('Change dates', open), button('Cancel trip', go('trip', 'cancelTrip'))) : d.off === trip && el('div', { className: 'keys' }, button('I’m back early', go('trip', 'endBreak'))));
  return [header('Time off', 'Your streak waits for you either way.'), el('div', { className: 'columns' }, first, (!care || trip?.to >= today) && second),
    el('div', { className: 'after' }, text('ash small', `Each day starts at ${clock(d.dayStart)}.${d.browser ? ' Days off and trips open your phone’s apps too.' : ''}`))];
}

// Sites

function siteList(chosen, toggle, add) {
  const all = [...SITES.map(s => s.host), ...chosen.filter(h => !SITES.some(s => s.host === h))];
  return [
    form(async () => {
      const field = document.getElementById('site'), site = readSite(field.value), say = s => { errors.sites = s; document.getElementById('error-sites').textContent = s; };
      if (site.error) return say(site.error);
      // The browser asks before this may touch a site that isn't on the list below.
      if (!await chrome.permissions.request({ origins: [`*://*.${site.host}/*`] })) return;
      say(''); field.value = '';
      add(site.host);
    }, input('site', { placeholder: 'Another site, such as 9gag.com', ariaLabel: 'Another site' }), el('button', {}, 'Block it')),
    error('sites'),
    el('div', { className: 'options sites' }, all.map(host => el('label', {}, el('input', { type: 'checkbox', checked: chosen.includes(host), onchange: e => toggle(host, e.target.checked) }), el('span', {}, name(host))))),
  ];
}
const OPEN = 'Signing in elsewhere with these, Facebook messages and the videos inside NeetCode’s own pages still work.';

export const sites = (d, draw) => [header('Sites', `Blocked until today’s problems are solved. ${OPEN}`),
  el('div', { id: 'sites' }, siteList(d.sites, (host, on) => act(draw, 'sites', on ? 'block' : 'unblock', { host })(), host => act(draw, 'sites', 'block', { host })()))];

// Settings

const row = (title, about, control, key) => el('section', {}, el('div', {}, el('h2', {}, title), about && text('ash', about)), el('div', { style: 'display:grid' }, control, key && error(key)));
const readUsername = typed => typed.trim().replace(/\/+$/, '').split('/').pop().replace(/^@/, '');
const lists = (chosen, pick) => choices('Problem list', Object.entries(LISTS).map(([k, v]) => [k, v, ABOUT[k]]), chosen, pick);
const goals = (chosen, pick) => choices('Problems per day', [1, 2, 3, 4].map(n => [n, `${n}`]), chosen, pick, 'numbers');

export function settings(d, draw) {
  const today = Goal.on(d.goals, d.rules.day(now())), chosen = Goal.chosen(d.goals), go = (key, what, more) => act(draw, key, what, more)();
  return [header('Settings', d.browser ? 'These are the same on your phone.' : null), el('div', { className: 'rows' },
    row('Problems per day', chosen === today ? 'A higher number counts at once. A lower one starts tomorrow, unless today is done.' : `${today} today, then ${chosen} from tomorrow.`, goals(chosen, goal => go('goal', 'goal', { goal })), 'goal'),
    row('Problem list', 'You can switch any time. Solved problems count on both.', lists(d.list, list => go('list', 'list', { list })), 'list'),
    row('Sites lock again at', 'Solving after midnight still counts for the evening before.', el('select', { id: 'hour', ariaLabel: 'Sites lock again at', onchange: e => go('dayStart', 'dayStart', { hour: Number(e.target.value) }) }, [4, 5, 6, 7, 8, 9].map(h => el('option', { value: h, selected: h === d.dayStart }, clock(h)))), 'dayStart'),
    row('LeetCode username', null, form(b => { const username = readUsername(document.getElementById('username').value); if (username && username !== d.username) act(draw, 'username', 'username', { username })(b); }, input('username', { value: d.username, ariaLabel: 'LeetCode username' }), el('button', {}, 'Change')), 'username'),
    row('LeetCode Premium', 'Suggests the problems that need it too.', el('input', { type: 'checkbox', className: 'switch', checked: d.premium, ariaLabel: 'I have LeetCode Premium', onchange: e => go('premium', 'premium', { on: e.target.checked }) })),
    row('Phone', d.browser ? 'Linked. Your partner, days off, trips, passes, goal and progress are the same on both.' : WHERE, d.browser
      ? button('Unlink', async e => { const b = e.currentTarget; if (await sure('Unlink your phone?', 'Your progress and settings stay on both. Your partner stays on the phone, and days off approved there no longer open sites here.', 'Unlink')) act(draw, 'link', 'unlink')(b); })
      : form(b => act(draw, 'link', 'link', () => ({ code: document.getElementById('link').value }))(b), input('link', { placeholder: 'Code from your phone', ariaLabel: 'Code from your phone' }), el('button', {}, 'Link')), 'link'),
    row('Version', `This is ${chrome.runtime.getManifest().version}.${d.update ? ` ${d.update.version} is ready.` : ' New versions are offered here.'}`, d.update ? el('a', { className: 'button main', href: '#update' }, `Update to ${d.update.version}`)
      : button('Look for updates', async e => { const b = e.currentTarget; b.disabled = true; const { error } = await ask('newest', { now: true }); b.textContent = error ? 'GitHub can’t be reached' : 'You have the newest version'; })))];
}

// Updating

let busy = false;
export function update(d, draw) {
  const u = d.update;
  if (!u) return [header('You’re up to date', `This is version ${chrome.runtime.getManifest().version}.`)];
  return [header(`Version ${u.version} is ready`, u.news), el('div', { className: 'columns' }, canUpdate()
    ? card('Update now', 'The first time, choose the “DSA Everyday Browser” folder you loaded the extension from and allow changes to it. After that, one click is enough. It takes a few seconds, and your progress and settings stay.',
      el('div', { className: 'keys' }, el('button', { className: 'main', disabled: busy, onclick: async () => {
        busy = true; errors.update = ''; draw();
        errors.update = await install(u) ?? ''; busy = false; draw();
      } }, busy ? 'Updating…' : 'Update now'), button('Later', async () => { await ask('updateLater'); location.hash = 'today'; })), error('update'))
    : card('Update by hand', 'This browser doesn’t let extensions change their own folder. Download the new version, put its files in place of the old ones, then click the reload arrow on the extensions page. Your progress stays.',
      el('div', { className: 'keys' }, el('a', { className: 'button main', href: DOWNLOAD }, 'Download'), button('Later', async () => { await ask('updateLater'); location.hash = 'today'; }))))];
}

// The first time

export function setup(d, draw) {
  draft.list ??= d.list; draft.goal ??= 3; draft.sites ??= d.sites; draft.username ??= '';
  const start = el('button', { id: 'start', className: 'main', onclick: async () => {
    const username = readUsername(document.getElementById('username').value);
    if (!username) { errors.username = 'Enter your LeetCode username.'; draw(); return document.getElementById('username').focus(); }
    start.disabled = true; start.textContent = 'Looking you up on LeetCode…';
    errors.username = (await ask('start', { ...draft, username })).error ?? '';
    draw();
    if (errors.username) document.getElementById('username').focus();
  } }, 'Start blocking');
  return [el('div', { className: 'rows' },
    row('Have the Android app?', 'Open Browser in its settings, get a code and enter it here. Everything else comes from your phone.', form(b => act(draw, 'link', 'link', () => ({ code: document.getElementById('link').value, sites: draft.sites }))(b), input('link', { placeholder: 'Code from your phone', ariaLabel: 'Code from your phone' }), el('button', {}, 'Link')), 'link'),
    row('LeetCode username', 'Otherwise, start here. It’s the last part of your profile link: leetcode.com/u/name', input('username', { value: draft.username, placeholder: 'Username', ariaLabel: 'LeetCode username' }), 'username'),
    row('Problem list', null, lists(draft.list, v => { draft.list = v; draw(); })),
    row('Problems per day', 'Only accepted solutions to problems on your list count.', goals(draft.goal, v => { draft.goal = v; draw(); })),
    row('Blocked sites', OPEN, el('div', { id: 'sites' }, siteList(draft.sites, (host, on) => { draft.sites = on ? [...draft.sites, host] : draft.sites.filter(h => h !== host); }, host => { draft.sites = [...new Set([...draft.sites, host])]; draw(); })))), start];
}
