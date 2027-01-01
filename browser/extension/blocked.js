// Shown in place of a blocked site. Checks LeetCode by itself and goes on to the site if today is done.
import { load, ask, now } from './store.js';
import { blocked, name } from './sites.js';
import { quilt, ground } from './art.js';
import { due } from './update.js';
import { el, brand, problem, problemUrl, passButton, passes, toSolve, offer, look } from './ui.js';

const $ = id => document.getElementById(id);
let target = '', d, opening = false, checking = false;

/** Only a site from the list is opened, because any web page could link here with an address of its own. */
const safe = url => blocked(url, d.sites) ? url : '';

async function draw() {
  d = await load();
  target = safe(location.hash.slice(1));
  if (opening) return;
  const next = d.rules.next(d.state), [solve, why] = toSolve(d, d.rules.leftToday(d.state, now())), n = d.rules.passesLeft(d.state, now());
  $('title').textContent = `${target ? name(blocked(target, d.sites)) : 'This site'} is locked`;
  $('sub').textContent = `${solve} to unlock it for today.${why}`;
  $('window').replaceChildren(problem(d));
  $('keys').replaceChildren(...[next && el('a', { className: 'button main', href: problemUrl(next) }, 'Solve it on LeetCode'),
    el('button', { id: 'again', onclick: check, disabled: checking }, 'I solved it, check again'), passButton(d)].filter(Boolean));
  // Quiet, so it isn't a tempting way out, but there on the day it's needed.
  $('foot').replaceChildren(el('a', { className: 'quiet', href: 'app.html#time-off' }, 'Need a few days off?'), el('span', { className: 'mono mist' }, n ? `${passes(n)} left this week` : 'no passes left this week'));
  $('offer').replaceChildren(offer(due(d)) ?? '');
  quilt($('quilt'), look(d));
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
  if (document.hidden || !done && !d.off) return go();
  document.body.className = 'open';
  $('title').textContent = document.title = 'Unlocked';
  $('sub').textContent = d.off ? 'Your sites are open. Nothing to solve today.' : 'Solved. Your sites are open for today.';
  const l = look(d), begin = performance.now(), long = matchMedia('(prefers-reduced-motion: reduce)').matches ? 1 : 900;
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
addEventListener('resize', () => d && !opening && quilt($('quilt'), look(d)));
addEventListener('hashchange', draw);

$('brand').replaceChildren(brand());
await draw();
ask('newest', { force: true });
const seen = await ask('look');
if (seen.locked === false) opening || open(); else if (!document.hidden) check();
