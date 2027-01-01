import { ask, now } from './store.js';
import { PASS_MINUTES, MOST_A_DAY, addDays } from './rules.js';
import { plural, short } from './words.js';
export * from './words.js';

/** Makes an element. Text is always added as text, never as HTML. */
export function el(tag, props = {}, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) if (v !== undefined && v !== null) k in e && k !== 'list' ? e[k] = v : e.setAttribute(k, v);
  e.append(...children.flat().filter(c => c !== null && c !== undefined && c !== false));
  return e;
}
export const text = (className, ...words) => el('p', { className }, ...words);
export const button = (label, onclick, main) => el('button', { type: 'button', className: main ? 'main' : '', onclick }, label);
export const problemUrl = p => `https://leetcode.com/problems/${p.slug}/`;
export const brand = () => el('a', { className: 'brand', href: 'app.html#today' }, el('img', { src: 'icons/logo.svg', alt: '' }), 'DSA Everyday');

/** How the quilt looks now. */
export const look = (d, t = now()) => {
  const all = d.rules.problems, solved = all.filter(p => p.slug in d.state.solved).length;
  return { total: all.length, solved, due: d.ready ? Math.min(d.rules.leftToday(d.state, t), all.length - solved) : 0 };
};

/** Laid out like a command window, with today's problem as the selected line. */
export function problem(d, newTab) {
  const next = d.rules.next(d.state), l = look(d), left = l.total - l.solved, skipped = d.state.skipped.filter(s => d.rules.slugs.has(s) && !(s in d.state.solved)).length;
  return el('div', { className: 'card window' },
    el('div', { className: 'line' }, el('span', { className: 'ash small' }, d.rules.leftToday(d.state, now()) ? 'Today' : 'Next'), el('span', { className: 'ash mono' }, `${l.solved}/${l.total} solved`)),
    next ? el('a', { className: 'problem', href: problemUrl(next), target: newTab ? '_blank' : '' }, el('span', {}, el('b', {}, next.title), el('span', { className: 'small' }, `${next.difficulty}, ${next.category}`)), el('span', { className: 'mono' }, `#${next.id}`))
      : el('div', { className: 'problem' }, el('b', {}, 'Repeat any problem on your list')),
    el('div', { className: 'line' }, el('span', { className: 'ash small' }, !next ? 'Repeats count now that you’ve solved everything available' : skipped ? `${skipped} skipped, back after the rest` : `${plural(left, 'problem')} still pending`),
      el('span', { className: 'pair' }, skipped > 0 && button('Bring back', () => ask('unskip')), d.rules.canSkip(d.state) && el('button', { onclick: () => ask('skip'), ariaLabel: 'Skip this problem for now' }, 'Skip'))));
}

export const passes = n => n === 1 ? '1 pass' : `${n} passes`;
export const passButton = d => d.rules.passesLeft(d.state, now()) > 0 && button(`Emergency pass for ${PASS_MINUTES} minutes`, () => ask('pass'));
export const toSolve = (d, left) => d.rules.goalFor(d.state, d.rules.day(now())) > d.goal ? [`Solve ${left}`, ' One of today’s is for your trip.'] : [`Solve ${plural(left, 'problem')}`, ''];

/** The latest trip as a row of keys, one per day. A lit key is a day already earned. */
export function tripCard(d, ...more) {
  const t = d.rules.trip(d.state), today = d.rules.day(now()), cost = d.rules.cost(d.state), owed = d.rules.owed(d.state), packed = cost - owed;
  const [title, body] = t.from > today ? ['Pack for your trip', `${short(t.from)} to ${short(t.to)}. ${owed ? 'Every problem beyond today’s goal packs one day.' : 'All packed. Nothing to make up when you’re back.'}`]
    : t.to >= today ? ['On your trip', `Your sites stay open until ${short(addDays(t.to, 1))}. ${owed ? `${owed} to make up after, never more than ${MOST_A_DAY} problems a day.` : 'Nothing to make up after.'}`]
    : ['Welcome back', `${owed} left to make up from your trip, never more than ${MOST_A_DAY} problems a day.`];
  return el('section', { className: 'card' }, el('div', { className: 'line' }, el('h2', {}, title), el('span', { className: 'mono ash' }, `${packed}/${cost}`)), text('ash', body),
    el('div', { className: 'days', role: 'img', ariaLabel: `${packed} of ${cost} days earned` }, Array.from({ length: cost }, (_, i) => el('i', { className: i < packed ? 'lit' : '' }))), ...more);
}

/** Asks before something that can't be undone easily. */
export function sure(title, body, yes, no = 'Cancel') {
  return new Promise(done => {
    const finish = answer => { box.close(); box.remove(); done(answer); dispatchEvent(new Event('answered')); };
    const box = el('dialog', { className: 'card', oncancel: e => { e.preventDefault(); finish(false); } }, el('h2', {}, title), text('ash', body),
      el('div', { className: 'keys' }, button(no, () => finish(false), true), button(yes, () => finish(true))));
    document.body.append(box);
    box.showModal();
  });
}

/** After an update, until it is closed. */
const news = await fetch('/whats-new.txt').then(r => r.text()).catch(() => '');
export const welcome = d => d.welcome === chrome.runtime.getManifest().version && el('section', { className: 'card offer' }, el('div', {}, el('h2', {}, `Updated to version ${d.welcome}`), text('ash', news)),
  button('OK', () => ask('welcomed')));

/** "A new version is ready", wherever it fits. */
export const offer = latest => latest && el('section', { className: 'card offer' }, el('div', {}, el('h2', {}, `Version ${latest.version} is ready`), text('ash', latest.news)),
  el('div', { className: 'pair' }, button('Later', () => ask('updateLater')), el('a', { className: 'button main', href: 'app.html#update' }, 'Update')));
