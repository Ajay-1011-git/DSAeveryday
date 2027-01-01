import { load, ask, now } from './store.js';
import { quilt } from './art.js';
import { el, plural, problemUrl, look, clock, time } from './ui.js';

const open = url => { chrome.tabs.create({ url }); close(); };
let message = '';

async function draw() {
  const d = await load(), main = document.getElementById('main'), t = now(), l = look(d, t);
  quilt(document.getElementById('quilt'), l);
  const settings = el('button', { className: 'plain', onclick: () => { chrome.runtime.openOptionsPage(); close(); } }, 'Settings');
  if (!d.ready) return main.replaceChildren(
    el('h1', {}, 'Not set up yet'), el('p', { className: 'mist' }, 'Nothing is blocked until you add your LeetCode username.'),
    el('div', { className: 'keys', style: 'margin-top:18px' }, el('button', { className: 'main', onclick: settings.onclick }, 'Set up')));
  const left = d.rules.leftToday(d.state, t), next = d.rules.next(d.state), pass = d.rules.onPass(d.state, t);
  const [title, sub] = !left ? ['Unlocked', `Your sites stay open until ${clock(d.dayStart)}.`]
    : pass ? ['On a pass', `Your sites lock again at ${time(d.state.passUntil)}. ${left} still to solve today.`]
    : ['Locked', `Solve ${plural(left, 'problem')} and your sites open.`];
  main.replaceChildren(
    el('h1', {}, title), el('p', { className: 'mist' }, sub),
    ...(next ? [el('a', { className: 'problem', href: problemUrl(next), onclick: e => { e.preventDefault(); open(problemUrl(next)); } },
      el('span', {}, el('b', {}, next.title), el('span', { className: 'small' }, `${next.difficulty}, ${next.category}`)), el('span', { className: 'mono' }, `#${next.id}`))] : []),
    ...(left ? [el('div', { className: 'keys' }, el('button', { onclick: async e => {
      e.target.disabled = true; e.target.textContent = 'Checking LeetCode…';
      const r = await ask('check'); message = r.message ?? r.error ?? ''; draw();
    } }, 'I solved it, check again'))] : []),
    ...(message ? [el('p', { className: 'small mist', style: 'margin-top:12px', role: 'status' }, message)] : []),
    el('div', { className: 'line' }, settings, el('span', { className: 'mono mist' }, `${l.solved}/${l.total} solved`)));
}
draw();
