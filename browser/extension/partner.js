// Partners approve each other's days off, as in the app's Friends.kt. Runs only in the background part.
import * as cloud from './cloud.js';
import { addDays } from './rules.js';
import { merge, read, write, cleanCode, showCode, newCode, place, unlock } from './share.js';
import { load, save, now } from './store.js';
import { dayCount, short } from './words.js';

const NOW = { '.sv': 'timestamp' };
/** A sentence to show, for something that didn't work. */
export class Problem extends Error {}
const box = (name, state) => ({ name, state, since: NOW });
const gone = (me, id) => Object.fromEntries([`box/${me.id}/${id}`, `box/${id}/${me.id}`, `asks/${me.id}/${id}`, `asks/${id}/${me.id}`].map(k => [k, null]));
const NOBODY = { friendCode: '', friends: [], asks: [], mine: null };

export const real = d => d.friends.filter(f => f.bond === 'friends');
/** Each person has one. Null as well while an older version of the app has left several to choose from. */
export const partner = d => real(d).length === 1 ? real(d)[0] : null;

/** With no partner to ask, a few days off can be taken alone. Not on the day of a no or of ending with someone, or that would be the way around them. */
export const mayTakeAlone = (d, t = now()) => !real(d).length && d.refusedOn !== d.rules.day(t);
/** Ending with your partner counts like their no: today, only they could change it. `rest` is who stays. */
const ended = (d, rest = []) => real(d).length && !rest.some(f => f.bond === 'friends') ? { refusedBy: real(d)[0].id, refusedOn: d.rules.day(now()) } : {};

/**
 * The partner, if they may be asked today. The first one can approve at once. A later one can't until the next day, so
 * nobody switches just to hear a yes, and after a no only the same partner can change it that day.
 */
export function askable(d, t = now()) {
  const p = partner(d), today = d.rules.day(t);
  return p && (p.id === d.firstPartner || d.rules.day(p.since / 1000) < today) && (d.refusedOn !== today || p.id === d.refusedBy) ? p : null;
}

// Linking a phone

export async function link(typed, sites) {
  const code = cleanCode(typed), d = await load();
  if (code.length !== 8) throw new Problem('The code has 8 letters and numbers.');
  if (d.account) throw new Problem('This browser already has a partner code of its own. Choose “Stop using this” on the Partner page first.');
  const visitor = await cloud.signUp(), where = 'links/' + await place(code);
  let account;
  try {
    account = await unlock((await cloud.get(visitor, where)).box, code);
    await cloud.put(visitor, where, null);
  } catch (e) {
    if (e instanceof cloud.Refused) throw new Problem('That code doesn’t work. Get a new one on your phone: each works once, for 10 minutes.');
    throw e;
  } finally { await cloud.remove(visitor).catch(() => {}); }
  const o = await cloud.get(account, 'shared/' + account.id);
  if (!o) throw new Problem('Your phone hasn’t finished. Get a new code there.');
  const theirs = read(o.data);
  // The phone's settings and progress replace the browser's. Only the sites stay as they are here.
  await save({ account, ...theirs, browser: true, sharedBase: o.data, sharedRev: o.rev, ...(sites && { sites }) });
  await sync();
}

export async function unlink() {
  const { account } = await load();
  await cloud.put(account, 'shared/' + account.id, null);
  await stop();
}
/** The phone keeps the partner. Progress and settings stay here too. */
async function stop() { await save({ account: null, browser: false, sharedBase: '', sharedRev: 0, ...NOBODY, ...ended(await load()) }); }

/** Brings phone and browser to the same point. Whoever saves second starts over with the other's changes. */
async function share() {
  for (let attempt = 1; ; attempt++) {
    const d = await load(), { account } = d;
    if (!d.browser) return;
    const rev = await cloud.get(account, `shared/${account.id}/rev`);
    if (rev === null) return stop();
    const base = read(d.sharedBase), ours = write(d);
    let theirs = base, number = rev;
    if (rev === d.sharedRev) { if (ours === write(base)) return; } else {
      const o = await cloud.get(account, 'shared/' + account.id);
      if (!o) return stop();
      theirs = read(o.data); number = o.rev;
    }
    const both = merge(theirs, d, base), data = write(both);
    await save({ ...both, ...(both.friendCode ? {} : NOBODY) });
    if (data === write(theirs)) return save({ sharedBase: data, sharedRev: number });
    try {
      await cloud.put(account, 'shared/' + account.id, { rev: number + 1, data });
      return save({ sharedBase: data, sharedRev: number + 1 });
    } catch (e) { if (!(e instanceof cloud.Refused) || attempt === 5) throw e; }
  }
}

// Joining and leaving

export async function join(name) {
  const account = (await load()).account ?? await cloud.signUp();
  await save({ account });
  for (let attempt = 1; ; attempt++) {
    const code = newCode();
    try { await cloud.put(account, 'codes/' + code, account.id); } catch (e) {
      // Someone already has this one.
      if (e instanceof cloud.Refused && e.code < 404 && attempt < 5) continue;
      throw e;
    }
    await save({ friendName: name, friendCode: code });
    await cloud.put(account, 'names/' + account.id, name).catch(() => {});
    return sync();
  }
}

/** Removes everything to do with partners that is online. */
export async function leave() {
  await sync();
  const d = await load();
  await cloud.put(d.account, 'names/' + d.account.id, null).catch(() => {});
  await cloud.change(d.account, Object.assign({ ['codes/' + d.friendCode]: null }, ...d.friends.map(f => gone(d.account, f.id))));
  await save({ ...NOBODY, ...ended(d) });
  // A linked phone still needs the account for everything else.
  if (d.browser) return share();
  await cloud.remove(d.account);
  await save({ account: null });
}

// Partner requests

export async function add(typed) {
  const code = cleanCode(typed);
  await sync();
  const d = await load();
  if (code.length !== 8) throw new Problem('A partner code has 8 letters and numbers.');
  if (code === d.friendCode) throw new Problem('That’s your own code. Enter your partner’s.');
  const them = await cloud.get(d.account, 'codes/' + code);
  if (!them) throw new Problem(`Nobody has the code ${showCode(code)}. Check it with them.`);
  if (real(d)[0]) throw new Problem(`${real(d)[0].name} is your partner. Each person can have one.`);
  if (d.friends.some(f => f.id === them && f.bond === 'got')) return accept(them);
  const sent = d.friends.find(f => f.bond === 'sent');
  if (sent) throw new Problem(`You’ve already asked ${sent.name}. Take that back first.`);
  const name = await cloud.get(d.account, 'names/' + them).catch(() => null) || showCode(code);
  await cloud.change(d.account, { [`box/${d.account.id}/${them}`]: box(name, 'sent'), [`box/${them}/${d.account.id}`]: box(d.friendName, 'got') });
  await sync();
}

export async function accept(id) {
  await sync();
  const d = await load(), me = d.account, them = d.friends.find(f => f.id === id && f.bond === 'got');
  if (real(d)[0]) throw new Problem(`${real(d)[0].name} is your partner. Each person can have one.`);
  if (!them) throw new Problem('They’ve taken this request back.');
  // Everyone else who asked, or was asked, is let go at the same moment.
  await cloud.change(me, Object.assign({}, ...d.friends.filter(f => f.id !== id).map(f => gone(me, f.id)),
    { [`box/${me.id}/${id}`]: box(them.name, 'friends'), [`box/${id}/${me.id}`]: box(d.friendName, 'friends') }));
  await sync();
}

/** Ends a partnership, or turns down or takes back a request. */
export async function remove(ids) {
  const d = await load();
  await cloud.change(d.account, Object.assign({}, ...ids.map(id => gone(d.account, id))));
  // Before the sync, so it isn't reported as news.
  const friends = d.friends.filter(f => !ids.includes(f.id));
  await save({ friends, ...ended(d, friends) });
  await sync();
}

// Days off

/** Without a partner. */
export async function takeDays(days) {
  const d = await load(), t = now();
  if (!mayTakeAlone(d, t)) throw new Problem(real(d).length ? 'Your partner decides about days off.' : 'You can take days yourself from tomorrow.');
  await save({ state: d.rules.takeAlone(d.state, days, t) });
}

export async function askDays(days) {
  await sync();
  const d = await load(), t = now(), p = askable(d, t);
  if (!p) throw new Problem('You can’t ask for days off right now.');
  if (d.mine) throw new Problem(`You’ve already asked ${d.mine.name}.`);
  const mine = { id: p.id, name: p.name, days, from: d.rules.careFrom(d.state, t), taken: d.rules.careTaken(d.state, t) };
  await cloud.put(d.account, `asks/${p.id}/${d.account.id}`, { name: d.friendName, days, from: mine.from, taken: mine.taken, at: NOW });
  await save({ mine });
  await share();
}

export async function cancelAsk() {
  // They may have answered a moment ago, and a yes shouldn't be thrown away.
  await sync();
  const { account, mine } = await load();
  if (!mine) return;
  await cloud.put(account, `asks/${mine.id}/${account.id}`, null);
  await save({ mine: null });
  await share();
}

export async function answer(id, yes) {
  const { account, asks } = await load(), ask = asks.find(a => a.id === id);
  if (!ask) return;
  try { await cloud.put(account, `asks/${account.id}/${id}/answer`, yes ? 'yes' : 'no'); } catch (e) {
    if (!(e instanceof cloud.Refused)) throw e;
    await sync();
    throw new Problem(`${ask.name} has taken this request back.`);
  }
  await save({ asks: asks.filter(a => a.id !== id) });
}

// Staying up to date

/** Gets everything new from the phone and the partner. Returns what to tell about, each {title, body, page}. */
export async function sync() {
  if (!await cloud.on() || !(await load()).account) return [];
  try { return await look(); } catch (e) {
    // The account was removed. Starting over is the only way on.
    if (e instanceof cloud.Refused && /USER_NOT_FOUND|USER_DISABLED|INVALID_REFRESH_TOKEN|TOKEN_EXPIRED/.test(e.why)) { await stop(); return []; }
    throw e;
  }
}

async function look() {
  // First, so an answer the phone has already dealt with isn't mistaken for a request taken back.
  await share();
  const d = await load(), me = d.account;
  if (!me || !d.friendCode) return [];
  const [boxes, requests, reply] = await Promise.all([cloud.get(me, 'box/' + me.id), cloud.get(me, 'asks/' + me.id), d.mine && cloud.get(me, `asks/${d.mine.id}/${me.id}`)]);
  const friends = Object.entries(boxes ?? {}).map(([id, o]) => ({ id, name: o.name, bond: o.state, since: o.since }));
  const asks = Object.entries(requests ?? {}).filter(([id, o]) => !o.answer && friends.some(f => f.id === id && f.bond === 'friends'))
    .map(([id, { name, days, from, taken }]) => ({ id, name, days, from, taken }));
  const news = [], had = id => d.friends.find(f => f.id === id), fresh = { friends, asks };
  for (const a of asks) if (!d.asks.some(b => b.id === a.id && b.from === a.from && b.days === a.days)) news.push({ title: `${a.name} asks for ${dayCount(a.days)} off`, body: 'Click to say yes or no.', page: 'partner' });
  for (const f of friends) {
    if (f.bond === 'got' && !had(f.id)) news.push({ title: `${f.name} wants to be your partner`, body: 'Partners approve each other’s days off.', page: 'partner' });
    if (f.bond === 'friends' && had(f.id)?.bond === 'sent') news.push({ title: `${f.name} is your partner now`, body: 'You approve each other’s days off.', page: 'partner' });
  }
  for (const f of real(d)) if (!friends.some(x => x.id === f.id)) news.push({ title: `${f.name} is no longer your partner`, body: 'Add someone else to approve your days off.', page: 'partner' });
  const settled = d.mine && (!reply || reply.answer);
  if (settled) {
    fresh.mine = null;
    if (reply?.answer === 'yes') fresh.state = d.rules.takeCare(d.state, d.mine.from, d.mine.days);
    if (reply?.answer === 'no') Object.assign(fresh, { refusedBy: d.mine.id, refusedOn: d.rules.day(now()) });
    if (reply) news.push(reply.answer === 'yes' ? { title: `${d.mine.name} said yes`, body: `Nothing to solve until ${short(addDays(d.mine.from, d.mine.days))}. Take care.`, page: 'time-off' }
      : { title: `${d.mine.name} said no`, body: 'Today’s goal stays as it is.', page: 'time-off' });
  }
  if (!d.firstPartner && partner(fresh)) fresh.firstPartner = partner(fresh).id;
  // Saved before it is cleared online, here and for the phone, so an answer can't get lost in between.
  await save(fresh);
  await share();
  if (settled) await cloud.put(me, `asks/${d.mine.id}/${me.id}`, null).catch(() => {});
  return news;
}
