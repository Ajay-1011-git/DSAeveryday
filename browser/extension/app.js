// The extension's own window: setup the first time, and after that one page each for today, partner, time off, sites and settings.
import { load, ask, now } from './store.js';
import { quilt } from './art.js';
import { due } from './update.js';
import { el, text, brand, look, offer, welcome, short } from './ui.js';
import * as pages from './pages.js';

const PAGES = { today: 'Today', partner: 'Partner', 'time-off': 'Time off', sites: 'Sites', settings: 'Settings' };
const page = () => { const p = location.hash.slice(1); return p in PAGES || p === 'update' ? p : 'today'; };
let d;

/** What each line of the menu says about itself. */
function facts() {
  const waiting = d.asks.length + d.friends.filter(f => f.bond === 'got').length, left = d.rules.leftToday(d.state, now()), trip = d.rules.trip(d.state);
  const friends = d.friends.filter(f => f.bond === 'friends');
  return {
    today: d.off ? 'off' : left ? `${left} left` : 'done',
    partner: waiting ? el('span', { className: 'mono news' }, `${waiting}`) : friends.length === 1 ? friends[0].name : friends.length ? 'choose one' : 'none yet',
    'time-off': d.off ? `to ${short(d.off.to)}` : d.mine ? 'asked' : trip && trip.from > d.rules.day(now()) ? short(trip.from) : 'none',
    sites: `${d.sites.length}`, settings: '',
  };
}

const canvas = () => el('canvas', { ariaHidden: 'true' });

function build() {
  if (!d.ready) return [el('aside', {}, el('div', {}, brand(), el('h1', {}, 'Set up your browser'), text('mist', 'Distracting sites stay blocked until LeetCode shows you’ve solved today’s problems.')), canvas()),
    el('main', { id: 'page' }, pages.setup(d, draw))];
  const at = page(), f = facts();
  return [
    el('nav', { ariaLabel: 'Pages' }, brand(), ...Object.entries(PAGES).map(([key, title]) => el('a', { href: '#' + key, ...(key === at && { 'aria-current': 'page' }) }, title, f[key] instanceof Node ? f[key] : el('span', { className: 'mono' }, f[key]))),
      el('p', { className: 'mono foot' }, `version ${chrome.runtime.getManifest().version}`)),
    at === 'today' ? el('main', { id: 'page' }, el('div', { className: 'words' }, offer(due(d)) || welcome(d), pages.today(d, draw)), canvas())
      : el('main', { id: 'page' }, at !== 'update' && (offer(due(d)) || welcome(d)), pages[at.replace('-o', 'O')](d, draw)),
  ];
}

async function draw() {
  // A question that is open is answered first. Closing it draws the page again.
  if (document.querySelector('dialog')) return;
  d = await load();
  // Typing and the place on the page survive being drawn again.
  const typed = new Map([...document.querySelectorAll('input[id]:not([type=checkbox], [type=radio])')].map(i => [i.id, i.value])), focus = document.activeElement?.id, y = scrollY;
  document.body.className = !d.ready ? 'setup' : page() === 'today' ? 'split' : '';
  document.body.replaceChildren(...build());
  for (const [id, value] of typed) { const i = document.getElementById(id); if (i && !i.dataset.fresh) i.value = value; }
  if (focus) document.getElementById(focus)?.focus();
  scrollTo(0, y);
  paint();
}
function paint() {
  const c = document.querySelector('canvas');
  if (c) quilt(c, d.ready ? look(d) : { total: Number(pages.draft.list?.slice(-3) ?? 150), solved: 0, due: pages.draft.goal ?? 3 });
}

await draw();
chrome.storage.onChanged.addListener(c => { if (Object.keys(c).some(k => !['updateChecked', 'sharedBase', 'sharedRev'].includes(k))) draw(); });
addEventListener('hashchange', () => { pages.forget(); scrollTo(0, 0); draw(); });
addEventListener('resize', paint);
addEventListener('answered', draw);
document.addEventListener('visibilitychange', () => document.hidden || ask('sync'));
ask('newest', { force: true });
if (d.ready) ask('check'); else {
  const { username } = await ask('who');
  // Filled in if this browser is signed in to LeetCode, unless they've begun typing.
  const field = document.getElementById('username');
  if (username && field && !field.value) field.value = pages.draft.username = username;
}
