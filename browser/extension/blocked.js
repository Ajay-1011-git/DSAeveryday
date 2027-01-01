// Shown in place of a blocked site. Checks LeetCode by itself and goes on to the site if today is done.
import { load, ask, now } from './store.js';
import { blocked, name } from './sites.js';
import { PASS_MINUTES } from './rules.js';
import { quilt, ground } from './art.js';
import { el, plural, problemUrl, look } from './ui.js';

const $ = id => document.getElementById(id);
let target = '', d, opening = false, checking = false;

/** Only a site from the list is opened, because any web page could link here with an address of its own. */
const safe = url => blocked(url, d.sites) ? url : '';

async function draw() {
  d = await load();
  target = safe(location.hash.slice(1));
  if (opening) return;
  const left = d.rules.leftToday(d.state, now()), next = d.rules.next(d.state), total = d.rules.problems.length, l = look(d, now());
  $('title').textContent = `${target ? name(blocked(target, d.sites)) : 'This site'} is locked`;
  $('sub').textContent = `Solve ${plural(left, 'problem')} to unlock it for today.`;
  const words = next ? [el('span', {}, el('b', {}, next.title), el('span', { className: 'small' }, `${next.difficulty}, ${next.category}`)), el('span', { className: 'mono' }, `#${next.id}`)]
    : [el('b', {}, 'Repeat any problem on your list')];
  $('window').replaceChildren(
    el('div', { className: 'line' }, el('span', { className: 'ash small' }, 'Today'), el('span', { className: 'ash mono' }, `${l.solved}/${total} solved`)),
    el(next ? 'a' : 'div', { className: 'problem', ...(next && { href: problemUrl(next) }) }, ...words),
    el('div', { className: 'line' }, el('span', { className: 'ash small' }, next ? `${plural(total - l.solved, 'problem')} still pending` : 'Repeats count now that you’ve solved everything available'),
      d.rules.canSkip(d.state) ? el('button', { onclick: () => ask('skip'), ariaLabel: 'Skip this problem for now' }, 'Skip') : null));
  const passes = d.rules.passesLeft(d.state, now());
  $('keys').replaceChildren(
    ...(next ? [el('a', { className: 'button main', href: problemUrl(next) }, 'Solve it on LeetCode')] : []),
    el('button', { id: 'again', onclick: check, disabled: checking }, 'I solved it, check again'),
    ...(passes ? [el('button', { onclick: () => ask('pass') }, `Emergency pass for ${PASS_MINUTES} minutes`)] : []),
    el('p', { className: 'mono mist', style: 'text-align:center;margin-top:8px' }, passes ? `${plural(passes, 'pass').replace('passs', 'passes')} left this week` : 'no passes left this week'));
  quilt($('quilt'), l);
}

async function check() {
  if (checking || opening) return;
  checking = true;
  $('again').disabled = true;
  $('status').textContent = 'Checking LeetCode…';
  const { message, error } = await ask('check');
  checking = false;
  $('again').disabled = false;
  $('status').textContent = opening ? '' : message ?? error ?? '';
}

/** The quilt turns and goes green for a moment before the site opens. */
async function open() {
  if (opening) return;
  opening = true;
  d = await load();
  const go = () => target ? location.replace(target) : null;
  const done = d.rules.done(d.state, now());
  if (document.hidden || !done) return go();
  document.body.className = 'open';
  $('title').textContent = document.title = 'Unlocked';
  $('sub').textContent = 'Solved. Your sites are open for today.';
  const l = look(d, now()), begin = performance.now(), long = matchMedia('(prefers-reduced-motion: reduce)').matches ? 1 : 900;
  const frame = t => {
    const e = Math.min(1, (t - begin) / long);
    document.body.style.background = ground(e);
    quilt($('quilt'), l, e);
    if (e < 1) requestAnimationFrame(frame); else setTimeout(go, 250);
  };
  requestAnimationFrame(frame);
}

chrome.storage.onChanged.addListener(changes => changes.closed?.newValue === false ? open() : draw());
document.addEventListener('visibilitychange', () => document.hidden || check());
addEventListener('resize', () => d && !opening && quilt($('quilt'), look(d, now())));
addEventListener('hashchange', draw);

await draw();
const seen = await ask('look');
if (seen.locked === false) opening || open(); else if (!document.hidden) check();
