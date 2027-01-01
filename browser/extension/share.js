// What this browser and a linked phone have in common, and how changes made on both are brought together.
// The app does exactly the same in Shared.kt. No browser code, so it can be tested.

const SETTINGS = ['username', 'list', 'goals', 'dayStart', 'premium', 'friendName', 'friendCode', 'mine', 'refusedBy', 'refusedOn', 'firstPartner', 'browser'];
export const SHARED = ['state', ...SETTINGS];

/** As text, in the app's own format. The same things always give the same text. */
export function write(d) {
  const s = d.state;
  return JSON.stringify({
    v: 1,
    state: {
      solved: Object.fromEntries(Object.entries(s.solved).sort(([a], [b]) => a < b ? -1 : 1)),
      credits: s.credits.map(c => [c.day, c.slug, c.redo ? 'REDO' : 'NEW']),
      doneDays: [...s.doneDays].sort(), lastProcessed: Math.floor(s.last), passes: s.passes, passUntil: Math.floor(s.passUntil), skipped: s.skipped,
      breaks: s.breaks.map(b => [b.from, b.to, b.why, b.packed]),
    },
    username: d.username, list: d.list.replace('neetcode', 'NEETCODE_'),
    goal: d.goals.now, goalLater: d.goals.later ?? 0, goalFrom: d.goals.from ?? '',
    dayStart: d.dayStart, premium: d.premium, friendName: d.friendName, friendCode: d.friendCode,
    ...(d.mine && { mine: [d.mine.id, d.mine.name, d.mine.days, d.mine.from, d.mine.taken] }),
    refusedBy: d.refusedBy ?? '', refusedOn: d.refusedOn ?? '', firstPartner: d.firstPartner ?? '', browser: d.browser,
  });
}

export function read(text) {
  const o = JSON.parse(text), s = o.state, [id, name, days, from, taken] = o.mine ?? [];
  return {
    state: {
      solved: s.solved, credits: s.credits.map(([day, slug, kind]) => ({ day, slug, redo: kind === 'REDO' })), doneDays: s.doneDays, last: s.lastProcessed,
      passes: s.passes, passUntil: s.passUntil, skipped: s.skipped, breaks: s.breaks.map(([from, to, why, packed]) => ({ from, to, why, packed })),
    },
    username: o.username, list: o.list.toLowerCase().replace('_', ''),
    goals: o.goalLater ? { now: o.goal, later: o.goalLater, from: o.goalFrom } : { now: o.goal },
    dayStart: o.dayStart, premium: o.premium, friendName: o.friendName, friendCode: o.friendCode, mine: o.mine ? { id, name, days, from, taken } : null,
    refusedBy: o.refusedBy || null, refusedOn: o.refusedOn || null, firstPartner: o.firstPartner || null, browser: !!o.browser,
  };
}

const same = (a, b) => JSON.stringify(a ?? null) === JSON.stringify(b ?? null);

/** What the other side saved (`theirs`) and what changed here (`ours`) since both were the same (`base`). */
export function merge(theirs, ours, base) {
  return {
    state: mergeState(theirs.state, ours.state, base.state),
    ...Object.fromEntries(SETTINGS.map(k => [k, same(ours[k], base[k]) ? theirs[k] : ours[k]])),
  };
}

function mergeState(theirs, ours, base) {
  const key = b => b.from + b.to + b.why, credit = c => c.day + c.slug;
  const before = new Set(base.breaks.map(key)), now = new Map(ours.breaks.map(b => [key(b), b]));
  const kept = theirs.breaks.filter(b => now.has(key(b)) || !before.has(key(b)))
    // Both sides see the same solutions, so the higher count is right and adding them up would be wrong.
    .map(b => ({ ...b, packed: Math.max(b.packed, now.get(key(b))?.packed ?? 0) }));
  const there = new Set(kept.map(key)), credited = new Set([...theirs.credits, ...base.credits].map(credit)), known = [...base.passes];
  const solved = Object.fromEntries(Object.entries(theirs.solved).filter(([slug]) => !(slug in base.solved) || slug in ours.solved));
  for (const [slug, t] of Object.entries(ours.solved)) if (!(slug in base.solved)) solved[slug] = Math.min(t, solved[slug] ?? t);
  return {
    solved,
    credits: [...theirs.credits, ...ours.credits.filter(c => !credited.has(credit(c)))],
    doneDays: [...new Set([...theirs.doneDays, ...ours.doneDays.filter(d => !base.doneDays.includes(d))])],
    last: Math.max(theirs.last, ours.last),
    // Two can be used on the same day, so each one is counted.
    passes: [...theirs.passes, ...ours.passes.filter(d => { const i = known.indexOf(d); if (i >= 0) known.splice(i, 1); return i < 0; })],
    passUntil: Math.max(theirs.passUntil, ours.passUntil),
    skipped: same(ours.skipped, base.skipped) ? theirs.skipped : ours.skipped,
    breaks: [...kept, ...ours.breaks.filter(b => !before.has(key(b)) && !there.has(key(b)))],
  };
}

// The code that links them

const LETTERS = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'; // None that look alike.
export const cleanCode = typed => [...typed.toUpperCase()].filter(c => LETTERS.includes(c)).join('');
export const showCode = code => code.match(/.{1,4}/g)?.join('-') ?? '';
export const newCode = () => Array.from({ length: 8 }, () => { let n; do n = crypto.getRandomValues(new Uint8Array(1))[0]; while (n >= 248); return LETTERS[n % 31]; }).join('');

const hash = text => crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
export const place = async code => [...new Uint8Array(await hash('place' + code))].map(b => b.toString(16).padStart(2, '0')).join('');
/** Opens what the phone left for this code: {id, refresh}. */
export async function unlock(box, code) {
  const all = Uint8Array.from(atob(box), c => c.charCodeAt(0)), key = await crypto.subtle.importKey('raw', await hash('key' + code), 'AES-GCM', false, ['decrypt']);
  return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: all.slice(0, 12) }, key, all.slice(12))));
}
