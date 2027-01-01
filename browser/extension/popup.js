import { load, ask, now } from './store.js';
import { quilt } from './art.js';
import { el, button, problemUrl, look, clock, time, short, toSolve } from './ui.js';
import { addDays } from './rules.js';
import { due } from './update.js';

const open = url => { chrome.tabs.create({ url }); close(); };
let message = '';

async function draw() {
  const d = await load(), main = document.getElementById('main'), t = now(), l = look(d, t);
  quilt(document.getElementById('quilt'), l);
  const go = page => open(chrome.runtime.getURL('app.html#' + page));
  const settings = el('button', { className: 'plain quiet', onclick: () => go('today') }, 'Open DSA Everyday');
  if (!d.ready) return main.replaceChildren(
    el('h1', {}, 'Not set up yet'), el('p', { className: 'mist' }, 'Nothing is blocked until you add your LeetCode username.'),
    el('div', { className: 'keys', style: 'margin-top:18px' }, el('button', { className: 'main', onclick: settings.onclick }, 'Set up')));
  const left = d.rules.leftToday(d.state, t), next = d.rules.next(d.state), pass = d.rules.onPass(d.state, t);
  const waiting = [...d.asks, ...d.friends.filter(f => f.bond === 'got')], update = due(d);
  const [title, sub] = d.off ? [d.off.why === 'CARE' ? 'Take care' : 'Away', `Nothing to solve until ${short(addDays(d.off.to, 1))}.`] : !left ? ['Unlocked', `Your sites stay open until ${clock(d.dayStart)}.`]
    : pass ? ['On a pass', `Your sites lock again at ${time(d.state.passUntil)}. ${left} still to solve today.`]
    : ['Locked', `${toSolve(d, left)[0]} and your sites open.`];
  main.replaceChildren(
    el('h1', {}, title), el('p', { className: 'mist' }, sub),
    ...(waiting.length ? [el('div', { className: 'keys' }, button(waiting.length === 1 ? `${waiting[0].name} is waiting for your answer` : `${waiting.length} requests are waiting for you`, () => go('partner'), true))] : []),
    ...(next ? [el('a', { className: 'problem', href: problemUrl(next), onclick: e => { e.preventDefault(); open(problemUrl(next)); } },
      el('span', {}, el('b', {}, next.title), el('span', { className: 'small' }, `${next.difficulty}, ${next.category}`)), el('span', { className: 'mono' }, `#${next.id}`))] : []),
    ...(left ? [el('div', { className: 'keys' }, el('button', { onclick: async e => {
      e.target.disabled = true; e.target.textContent = 'Checking LeetCode…';
      const r = await ask('check'); message = r.message ?? r.error ?? ''; draw();
    } }, 'I solved it, check again'))] : []),
    ...(message ? [el('p', { className: 'small mist', style: 'margin-top:12px', role: 'status' }, message)] : []),
    ...(update ? [el('div', { className: 'keys' }, button(`Update to version ${update.version}`, () => go('update')))] : []),
    el('div', { className: 'line' }, settings, el('span', { className: 'mono mist' }, `${l.solved}/${l.total} solved`)));
}
draw();
chrome.storage.onChanged.addListener(draw);
ask('sync');
ask('newest', { force: true });
