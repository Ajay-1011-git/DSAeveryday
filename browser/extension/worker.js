// Runs in the background: blocks the sites, checks LeetCode, and is the only part that changes anything.
import { Goal, dayOf, nextDay } from './rules.js';
import { load, save, now, LISTS } from './store.js';
import { OPEN_HOSTS, addresses, blocked, openFilters, readSite } from './sites.js';
import { recent, signedIn } from './leetcode.js';

const PAGE = chrome.runtime.getURL('blocked.html');
const MAIN = { resourceTypes: ['main_frame'] };

// Blocking

/** Blocks or opens the sites, whichever is right at this moment. */
async function enforce() {
  const d = await load();
  const addRules = !d.locked || !d.sites.length ? [] : [
    { id: 1, priority: 1, action: { type: 'redirect', redirect: { regexSubstitution: PAGE + '#\\0' } },
      condition: { ...MAIN, regexFilter: '^https?://.*', requestDomains: addresses(d.sites), excludedRequestDomains: OPEN_HOSTS } },
    ...openFilters.map((urlFilter, i) => ({ id: i + 2, priority: 2, action: { type: 'allow' }, condition: { ...MAIN, urlFilter } })),
  ];
  // The browser keeps these itself, so sites stay blocked while this part sleeps.
  const old = await chrome.declarativeNetRequest.getDynamicRules();
  await chrome.declarativeNetRequest.updateDynamicRules({ removeRuleIds: old.map(r => r.id), addRules });
  if (d.closed !== d.locked) await save({ closed: d.locked });
  if (d.locked) for (const tab of await chrome.tabs.query({})) close(tab.id, tab.url, d);
  badge(d);
  const t = now();
  const change = d.rules.onPass(d.state, t) ? Math.min(d.state.passUntil, nextDay(t, d.dayStart)) : nextDay(t, d.dayStart);
  chrome.alarms.create('change', { when: change * 1000 + 500 });
  return d;
}

/** For pages that were already open, and sites that change page without loading a new one. */
function close(id, url, d) {
  if (url && d.locked && blocked(url, d.sites)) chrome.tabs.update(id, { url: PAGE + '#' + url }).catch(() => {});
}

function badge(d) {
  const left = d.ready ? d.rules.leftToday(d.state, now()) : 0;
  chrome.action.setBadgeText({ text: !d.ready ? '!' : left ? `${left}` : '' });
  chrome.action.setBadgeBackgroundColor({ color: d.locked || !d.ready ? '#FF4A26' : '#1F7A58' });
  chrome.action.setBadgeTextColor({ color: '#FFFFFF' });
  chrome.action.setTitle({ title: !d.ready ? 'DSA Everyday: set up' : left ? `DSA Everyday: ${left} to solve today` : 'DSA Everyday: done for today' });
}

// Checking LeetCode

/** {message} says why today isn't done yet. */
async function check() {
  const d = await load();
  if (!d.ready) return { message: 'Add your LeetCode username first.' };
  let found;
  try { found = await recent(d.username); } catch { return { message: 'Couldn’t reach LeetCode. Check your internet and try again.' }; }
  if (found.missing) return { message: `LeetCode has no user called ${d.username}.`, missing: true };
  const t = now(), state = d.rules.apply(d.state, found.list, t);
  await save({ state });
  await enforce();
  return { message: d.rules.done(state, t) ? null : explain(d, state, found.list, t) };
}

/** Says why something solved today did not unlock, instead of only "still locked". */
function explain(d, state, list, t) {
  const counted = d.rules.solvedToday(state, t);
  if (counted) return `${counted} counted today. ${d.rules.leftToday(state, t)} more to go.`;
  const latest = list.filter(s => d.rules.day(s.time) === d.rules.day(t)).sort((a, b) => b.time - a.time)[0];
  if (!latest) return 'No accepted solution yet today.';
  return d.rules.slugs.has(latest.slug) ? `You’ve solved ${latest.title} before, and this week’s 2 repeats are used.`
    : `${latest.title} isn’t in the ${LISTS[d.list]}, so it doesn’t count.`;
}

/** Older solutions, which LeetCode only tells the person signed in. They tick off the list and earn nothing. */
async function addOlder(username) {
  const me = await signedIn();
  if (me?.username.toLowerCase() !== username.toLowerCase()) return;
  const { state } = await load();
  await save({ state: { ...state, solved: { ...Object.fromEntries(me.solved.map(slug => [slug, 1])), ...state.solved } } });
}

// What the pages ask for

const LATER = { error: 'You can make this easier once today’s problems are done.' };
const actions = {
  look: async () => ({ locked: (await enforce()).locked }),
  check,
  who: async () => ({ username: (await signedIn())?.username ?? '' }),

  async start({ username, list, goal, sites }) {
    if ((await load()).ready) return {};
    let found;
    try { found = await recent(username); } catch { return { error: 'Couldn’t reach LeetCode. Check your internet and try again.' }; }
    if (found.missing) return { error: `LeetCode has no user called ${username}.` };
    await save({ username, list, goals: { now: goal }, sites });
    await check();
    await addOlder(username);
    return {};
  },

  async username({ username }) {
    const d = await load();
    // A name that LeetCode no longer knows could never unlock anything.
    if (!d.mayRelax && !(await recent(d.username).catch(() => ({}))).missing) return LATER;
    let found;
    try { found = await recent(username); } catch { return { error: 'Couldn’t reach LeetCode. Check your internet and try again.' }; }
    if (found.missing) return { error: `LeetCode has no user called ${username}.` };
    await save({ username, state: { ...d.state, last: 0 } });
    await check();
    await addOlder(username);
    return {};
  },

  async goal({ goal }) {
    const d = await load();
    await save({ goals: Goal.change(d.goals, goal, dayOf(now(), d.dayStart), d.mayRelax) });
    await enforce();
    return {};
  },

  async list({ list }) {
    const { state } = await load();
    // Recent solutions are looked at again, in case some of them are only on the new list.
    await save({ list, state: { ...state, last: 0 } });
    await check();
    return {};
  },

  async dayStart({ hour }) {
    // Moving the hour can end today's lock early, so it always needs today done.
    if (!(await load()).mayRelax) return LATER;
    await save({ dayStart: hour });
    await enforce();
    return {};
  },

  async premium({ on }) { await save({ premium: on }); return {}; },

  async block({ host }) {
    const site = readSite(host);
    if (site.error) return site;
    const { sites } = await load();
    await save({ sites: [...new Set([...sites, site.host])] });
    await enforce();
    return {};
  },

  async unblock({ host }) {
    const { sites, mayRelax } = await load();
    if (!mayRelax) return { error: 'You can take sites off once today’s problems are done.' };
    await save({ sites: sites.filter(s => s !== host) });
    await enforce();
    return {};
  },

  async skip() { const d = await load(); await save({ state: d.rules.skip(d.state) }); return {}; },

  async pass() {
    const d = await load();
    await save({ state: d.rules.usePass(d.state, now()) });
    await enforce();
    return {};
  },
};

/** One thing at a time, or two changes at once could undo each other. */
let busy = Promise.resolve();
const inTurn = work => (busy = busy.then(work, work));

chrome.runtime.onMessage.addListener((message, sender, reply) => {
  if (sender.id !== chrome.runtime.id || !Object.hasOwn(actions, message.what)) return;
  inTurn(() => actions[message.what](message)).then(reply, error => { console.warn(error); reply({ error: 'That didn’t work. Try again.' }); });
  return true;
});

// Waking up

chrome.runtime.onInstalled.addListener(async ({ reason }) => {
  const d = await inTurn(enforce);
  if (reason === 'install' && !d.ready) chrome.runtime.openOptionsPage();
});
chrome.runtime.onStartup.addListener(() => inTurn(enforce));
// Only if missing: making it again on every wake-up would keep putting it off.
chrome.alarms.get('look').then(a => a ?? chrome.alarms.create('look', { periodInMinutes: 2 }));
chrome.alarms.onAlarm.addListener(({ name }) => inTurn(async () => {
  const d = await enforce();
  // While someone has LeetCode open, a solution is noticed without asking.
  if (name === 'look' && d.ready && !d.rules.done(d.state, now()) && (await chrome.tabs.query({ url: 'https://leetcode.com/*' })).length) await check();
}));
chrome.tabs.onUpdated.addListener(async (id, change) => {
  if (!change.url) return;
  const d = await load();
  close(id, change.url, d);
  // LeetCode goes to this address after submitting. Its public list needs a moment to catch up.
  if (d.locked && /^https:\/\/leetcode\.com\/problems\/[^/]+\/submissions\/\d+/.test(change.url)) setTimeout(() => inTurn(check), 4000);
});
