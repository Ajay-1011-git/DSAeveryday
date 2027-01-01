// Setting up for the first time, and every setting afterwards.
import { load, ask, now, LISTS } from './store.js';
import { Goal } from './rules.js';
import { SITES, name, readSite } from './sites.js';
import { quilt } from './art.js';
import { el, plural, look, clock, time } from './ui.js';

const ABOUT = { neetcode150: 'The core interview patterns', neetcode250: 'The same 150, plus 100 more' };
const main = document.getElementById('main');
const errors = {};
/** What is chosen during setup, before anything is saved. */
let draft, d;

const card = (key, title, about, ...rest) => el('section', { className: 'card' }, el('h2', {}, title), about && el('p', { className: 'ash small' }, about), ...rest,
  el('p', { className: 'error small', role: 'alert', id: 'error-' + key }, errors[key] ?? ''));

/** Saves one setting. What didn't work is said next to it. */
async function change(key, what, more) {
  errors[key] = (await ask(what, more)).error ?? '';
  await draw();
}

function choices(group, all, chosen, pick, extra = '') {
  return el('div', { className: 'options ' + extra, role: 'radiogroup', ariaLabel: group, style: `--n:${all.length}` }, ...all.map(([value, title, about]) =>
    el('label', {}, el('input', { type: 'radio', name: group, checked: value === chosen, onchange: () => pick(value) }), el('span', {}, title, about ? el('small', {}, about) : null))));
}

function sites(chosen, toggle, add) {
  const input = el('input', { type: 'text', placeholder: 'Another site, such as 9gag.com', ariaLabel: 'Another site', autocomplete: 'off', spellcheck: false, id: 'site' });
  const all = [...SITES.map(s => s.host), ...chosen.filter(h => !SITES.some(s => s.host === h))];
  return card('sites', 'Blocked sites', 'Signing in to other sites with them and Facebook messages still work. So do the videos inside NeetCode’s own pages.',
    el('div', { className: 'options sites' }, ...all.map(host =>
      el('label', {}, el('input', { type: 'checkbox', checked: chosen.includes(host), onchange: e => toggle(host, e.target.checked) }), el('span', {}, name(host))))),
    el('form', { onsubmit: async e => {
      e.preventDefault();
      const site = readSite(input.value);
      if (site.error) { errors.sites = site.error; document.getElementById('error-sites').textContent = site.error; return; }
      // The browser asks before this may touch a site that isn't on the list above.
      if (!await chrome.permissions.request({ origins: [`*://*.${site.host}/*`] })) return;
      errors.sites = '';
      await add(site.host);
    } }, input, el('button', {}, 'Block it')));
}

function setup() {
  document.getElementById('title').textContent = 'Set up DSA Everyday';
  document.getElementById('sub').textContent = 'Distracting sites stay blocked in this browser until LeetCode shows you’ve solved today’s problems.';
  const field = el('input', { type: 'text', id: 'username', value: draft.username, placeholder: 'Username', ariaLabel: 'LeetCode username', autocomplete: 'off', spellcheck: false, oninput: e => draft.username = e.target.value });
  const start = el('button', { id: 'start', className: 'main', onclick: async () => {
    const username = readUsername(draft.username);
    if (!username) { errors.username = 'Enter your LeetCode username.'; draw(); return field.focus(); }
    start.disabled = true; start.textContent = 'Looking you up on LeetCode…';
    errors.username = (await ask('start', { ...draft, username })).error ?? '';
    await draw();
    scrollTo({ top: 0, behavior: 'smooth' });
  } }, 'Start blocking');
  main.replaceChildren(
    card('username', 'LeetCode username', 'It’s the last part of your profile link: leetcode.com/u/name', el('form', { onsubmit: e => e.preventDefault() }, field)),
    card('list', 'Problem list', null, choices('list', Object.entries(LISTS).map(([k, v]) => [k, v, ABOUT[k]]), draft.list, v => { draft.list = v; draw(); })),
    card('goal', 'Problems per day', 'Only accepted solutions to problems on your list count.', choices('goal', [1, 2, 3, 4].map(n => [n, `${n}`]), draft.goal, v => draft.goal = v, 'numbers')),
    sites(draft.sites, (host, on) => draft.sites = on ? [...draft.sites, host] : draft.sites.filter(h => h !== host), host => { draft.sites = [...new Set([...draft.sites, host])]; draw(); }),
    start);
}

const readUsername = typed => typed.trim().replace(/\/+$/, '').split('/').pop().replace(/^@/, '');

function settings() {
  const t = now(), left = d.rules.leftToday(d.state, t), today = Goal.on(d.goals, d.rules.day(t)), chosen = Goal.chosen(d.goals);
  document.getElementById('title').textContent = !left ? 'Unlocked' : d.locked ? 'Locked' : 'On a pass';
  document.getElementById('sub').textContent = !left ? `Your sites stay open until ${clock(d.dayStart)}.`
    : d.locked ? `Solve ${plural(left, 'problem')} and your sites open.` : `Your sites lock again at ${time(d.state.passUntil)}. ${left} still to solve today.`;
  const field = el('input', { type: 'text', id: 'username', value: d.username, ariaLabel: 'LeetCode username', autocomplete: 'off', spellcheck: false });
  main.replaceChildren(
    sites(d.sites, (host, on) => change('sites', on ? 'block' : 'unblock', { host }), host => change('sites', 'block', { host })),
    card('goal', 'Problems per day', chosen === today ? 'A higher number counts at once. A lower one starts tomorrow, unless today is done.' : `${today} today, then ${chosen} from tomorrow.`,
      choices('goal', [1, 2, 3, 4].map(n => [n, `${n}`]), chosen, goal => change('goal', 'goal', { goal }), 'numbers')),
    card('list', 'Problem list', 'You can switch any time. Solved problems count on both.', choices('list', Object.entries(LISTS).map(([k, v]) => [k, v, ABOUT[k]]), d.list, list => change('list', 'list', { list }))),
    card('dayStart', 'Sites lock again at', 'Solving after midnight still counts for the evening before.',
      el('select', { id: 'hour', style: 'margin-top:16px;width:100%', ariaLabel: 'Sites lock again at', onchange: e => change('dayStart', 'dayStart', { hour: Number(e.target.value) }) },
        ...[4, 5, 6, 7, 8, 9].map(h => el('option', { value: h, selected: h === d.dayStart }, clock(h))))),
    card('username', 'LeetCode username', null, el('form', { onsubmit: e => { e.preventDefault(); const username = readUsername(field.value); if (username && username !== d.username) change('username', 'username', { username }); } }, field, el('button', {}, 'Change'))),
    el('section', { className: 'card' }, el('label', { className: 'check' }, 'I have LeetCode Premium', el('input', { type: 'checkbox', checked: d.premium, onchange: e => change('premium', 'premium', { on: e.target.checked }) }))));
}

async function draw() {
  d = await load();
  if (!d.ready) draft ??= { username: '', list: d.list, goal: 3, sites: d.sites };
  const keep = document.activeElement?.id;
  d.ready ? settings() : setup();
  const shown = d.ready || draft.list === d.list ? look(d, now()) : { total: 250, solved: 0, due: 0 };
  quilt(document.getElementById('quilt'), shown);
  if (keep) document.getElementById(keep)?.focus();
}

await draw();
// Typing isn't interrupted: only something that changes the lock redraws the page.
chrome.storage.onChanged.addListener(c => { if (d.ready && (c.closed || c.state)) draw(); });
addEventListener('resize', draw);
if (!d.ready) {
  const { username } = await ask('who');
  // Filled in if this browser is signed in to LeetCode, unless they've begun typing.
  if (username && !draft.username) { draft.username = username; draw(); }
}
