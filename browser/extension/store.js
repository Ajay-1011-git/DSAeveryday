import { Rules, Goal, FRESH, dayOf } from './rules.js';
import { SITES } from './sites.js';

export const LISTS = { neetcode150: 'NeetCode 150', neetcode250: 'NeetCode 250' };
const DEFAULTS = {
  username: '', list: 'neetcode150', goals: { now: 3 }, dayStart: 6, premium: false,
  sites: SITES.filter(s => s.on).map(s => s.host), state: FRESH,
  /** Whether the sites are blocked at this moment. Written only after the browser's rules have changed, so a page can trust it. */
  closed: false,
  // Partners. The account is made when someone starts using them, or comes from the phone.
  account: null, friendName: '', friendCode: '', friends: [], asks: [], mine: null, refusedBy: null, refusedOn: null, firstPartner: null,
  /** Whether a phone is linked, and what both last agreed on. */
  browser: false, sharedBase: '', sharedRev: 0,
  /** A newer version that is ready, {version, sha, news}, and the day "later" was chosen. */
  update: null, updateChecked: 0, updateLater: '',
  /** The version just updated to, until its note is closed. */
  welcome: '',
};

const lists = {};
export async function problems(list) {
  return lists[list] ??= (await (await fetch(`/lists/${list}.tsv`)).text()).trim().split('\n').map(line => {
    const [category, id, title, slug, difficulty, premium] = line.split('\t');
    return { category, id, title, slug, difficulty, premium: premium === '1' };
  });
}

export const now = () => Date.now() / 1000;

/** Settings and progress, with the rules that follow from them. */
export async function load() {
  const d = await chrome.storage.local.get(DEFAULTS);
  // Parts that came with a later version are missing in older data.
  d.state = { ...FRESH, ...d.state };
  d.goal = Goal.on(d.goals, dayOf(now(), d.dayStart));
  d.rules = new Rules(await problems(d.list), d);
  /** Nothing is blocked until there is an account to check, so setup can never trap you. */
  d.ready = d.username !== '';
  d.locked = d.ready && d.rules.locked(d.state, now());
  d.off = d.ready ? d.rules.breakToday(d.state, now()) : null;
  /** Rules can always be made stricter. They can only be relaxed before setup or once today is done. */
  d.mayRelax = !d.ready || d.rules.done(d.state, now());
  return d;
}
export const save = values => chrome.storage.local.set(values);

/** Asks the background part to do something. It does one thing at a time, so no change gets lost. */
export async function ask(what, more = {}) {
  const answer = await chrome.runtime.sendMessage({ what, ...more });
  return answer ?? { error: 'That didn’t work. Try again.' };
}
