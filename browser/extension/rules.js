// Every decision about locking, the same as in the Android app's Rules.kt, with no browser code, so it can be tested.
// Times are in seconds since 1970, days are text like 2027-01-01, which also sorts and compares as it should.

export const WEEKLY_REDOS = 2, WEEKLY_PASSES = 2, PASS_MINUTES = 15;
/** Catching up never asks for more than MOST_A_DAY. LONGEST_CARE is the most days off one request can ask for. */
export const MOST_A_DAY = 4, LONGEST_TRIP = 14, LONGEST_CARE = 5;
/** Days off in any 30 that someone without a partner can take without asking anyone. */
export const ALONE = 3;

/**
 * `breaks` are days without a goal, {from, to, why, packed}, both ends included, oldest first. A TRIP is planned ahead and
 * costs one extra problem per day, solved before or after it; `packed` counts those. CARE is days off a partner agreed to,
 * and costs nothing. Past ones stay, so the streak can step over them.
 */
export const FRESH = { solved: {}, credits: [], doneDays: [], last: 0, passes: [], passUntil: 0, skipped: [], breaks: [] };

const two = n => String(n).padStart(2, '0');
const write = d => `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`;
const read = day => { const [y, m, d] = day.split('-').map(Number); return new Date(y, m - 1, d); };
export const addDays = (day, n) => { const d = read(day); d.setDate(d.getDate() + n); return write(d); };
export const daysBetween = (a, b) => Math.round((read(b) - read(a)) / 86400000);
export const length = b => daysBetween(b.from, b.to) + 1;
const within = (day, b) => day >= b.from && day <= b.to;
const earlier = (a, b) => a < b ? a : b;
const week = day => addDays(day, -((read(day).getDay() + 6) % 7));

/** The day runs from `start` o'clock to the same hour tomorrow, so solving at 1 am still counts for the evening before. */
export function dayOf(time, start) {
  const d = new Date(time * 1000);
  if (d.getHours() < start) d.setDate(d.getDate() - 1);
  return write(d);
}

/** When the day `time` belongs to is over. */
export function nextDay(time, start) {
  const d = read(addDays(dayOf(time, start), 1));
  d.setHours(start);
  return d.getTime() / 1000;
}

/** Problems per day. A lower number can always be chosen, but `later` only takes over on `from`, never on an unfinished day. */
export const Goal = {
  on: (g, day) => g.later && g.from && day >= g.from ? g.later : g.now,
  chosen: g => g.later ?? g.now,
  /** `free` once today is done, when any change may count at once. */
  change: (g, to, today, free) => free || to >= Goal.on(g, today) ? { now: to } : { now: Goal.on(g, today), later: to, from: addDays(today, 1) },
};

export class Rules {
  constructor(problems, { goal = 1, dayStart = 6, premium = false } = {}) {
    Object.assign(this, { problems, goal, dayStart, premium });
    this.slugs = new Set(problems.map(p => p.slug));
  }

  day(time) { return dayOf(time, this.dayStart); }
  available() { return this.problems.filter(p => this.premium || !p.premium); }
  left(s) { return this.available().filter(p => !(p.slug in s.solved)); }

  /** The first unsolved problem in list order. Skipped ones wait until nothing else is left. */
  next(s) {
    const left = this.left(s);
    return left.find(p => !s.skipped.includes(p.slug)) ??
      left.sort((a, b) => s.skipped.indexOf(a.slug) - s.skipped.indexOf(b.slug))[0];
  }

  /** Changes only which problem is suggested. Today's goal stays the same, so skipping never unlocks anything. */
  skip(s) {
    const slug = this.next(s)?.slug;
    return slug ? { ...s, skipped: [...s.skipped.filter(x => x !== slug), slug] } : s;
  }
  canSkip(s) { return this.left(s).length > 1; }

  /** Counts new submissions, each {slug, time}. Running it twice on the same list changes nothing. */
  apply(start, submissions, now) {
    const s = { ...start, solved: { ...start.solved }, credits: [...start.credits], doneDays: [...start.doneDays] };
    const today = this.day(now);
    for (const { slug, time } of [...submissions].sort((a, b) => a.time - b.time)) {
      if (time <= start.last) continue;
      const day = this.day(time);
      // Not on this list, or solved before the extension was set up: remembered, but earns nothing.
      if (!this.slugs.has(slug) || start.last === 0 && day < today) { s.solved[slug] ??= time; continue; }
      if (s.credits.some(c => c.day === day && c.slug === slug)) continue;
      const before = s.solved[slug];
      const redo = before !== undefined && this.day(before) !== day;
      if (redo && this.redosLeft(s, day) === 0) continue;
      s.solved[slug] ??= time;
      s.credits.push({ day, slug, redo });
      const count = s.credits.filter(c => c.day === day).length, trip = this.trip(s);
      // Anything beyond the usual goal goes towards the trip, and so does everything solved while away.
      if (trip && this.owed(s) > 0 && (count > Math.min(this.goal, MOST_A_DAY - 1) || within(day, trip)))
        s.breaks = s.breaks.map(b => b === trip ? { ...b, packed: b.packed + 1 } : b);
      if (count >= this.goalFor(s, day) && !s.doneDays.includes(day)) s.doneDays.push(day);
    }
    // Never 0 after a check, or the next one would be treated as the first again.
    s.last = Math.max(s.last, 1, ...submissions.map(x => x.time));
    return s;
  }

  /** Repeats that may still count in `day`'s week. Unlimited once there is nothing new left to solve. */
  redosLeft(s, day) {
    if (!this.next(s)) return Infinity;
    return Math.max(0, WEEKLY_REDOS - s.credits.filter(c => c.redo && week(c.day) === week(day)).length);
  }

  solvedToday(s, now) { return s.credits.filter(c => c.day === this.day(now)).length; }
  done(s, now) { return s.doneDays.includes(this.day(now)); }
  leftToday(s, now) { return this.done(s, now) || this.breakToday(s, now) ? 0 : Math.max(1, this.goalFor(s, this.day(now)) - this.solvedToday(s, now)); }
  onPass(s, now) { return now < s.passUntil; }
  locked(s, now) { return !this.done(s, now) && !this.onPass(s, now) && !this.breakToday(s, now); }

  passesLeft(s, now) { return Math.max(0, WEEKLY_PASSES - s.passes.filter(d => week(d) === week(this.day(now))).length); }
  usePass(s, now) {
    return !this.locked(s, now) || !this.passesLeft(s, now) ? s
      : { ...s, passes: [...s.passes, this.day(now)], passUntil: now + PASS_MINUTES * 60 };
  }

  // Trips and days off

  /** The break covering `day`. Care comes first, so days off during a trip are free: falling ill there is not held against anyone. */
  breakOn(s, day) { const all = s.breaks.filter(b => within(day, b)); return all.find(b => b.why === 'CARE') ?? all[0] ?? null; }
  breakToday(s, now) { return this.breakOn(s, this.day(now)); }

  /** The latest trip: planned, under way, or over. */
  trip(s) { return s.breaks.findLast(b => b.why === 'TRIP') ?? null; }
  /** Extra problems the latest trip costs. Days a partner agreed to are free. */
  cost(s) {
    const t = this.trip(s);
    return t ? Array.from({ length: length(t) }, (_, i) => this.breakOn(s, addDays(t.from, i))).filter(b => b.why === 'TRIP').length : 0;
  }
  /** Extra problems the latest trip still needs. */
  owed(s) { return Math.max(0, this.cost(s) - (this.trip(s)?.packed ?? 0)); }

  /** What it takes to finish `day`: one more than usual while catching up, and a single one on the first day after care. */
  goalFor(s, day) {
    const trip = this.trip(s);
    if (!this.breakOn(s, day) && this.breakOn(s, addDays(day, -1))?.why === 'CARE') return 1;
    return trip && day > trip.to && this.owed(s) > 0 ? Math.max(this.goal, Math.min(this.goal + 1, MOST_A_DAY)) : this.goal;
  }

  /** A new trip can be planned, or a planned one changed, unless one is under way or still to be made up. */
  canPlanTrip(s, now) { const t = this.trip(s), today = this.day(now); return !t || t.from > today || t.to < today && this.owed(s) === 0; }

  /** Starts tomorrow at the earliest, so a trip never opens the sites today. */
  planTrip(s, from, to, now) {
    const today = this.day(now), last = this.trip(s), old = last?.from > today ? last : null;
    if (!this.canPlanTrip(s, now) || from <= today || to < from) return s;
    const trip = { from, to: earlier(to, addDays(from, LONGEST_TRIP - 1)), why: 'TRIP', packed: 0 };
    return { ...s, breaks: [...s.breaks.filter(b => b !== old), { ...trip, packed: Math.min(old?.packed ?? 0, length(trip)) }] };
  }
  /** Only before it starts. */
  cancelTrip(s, now) { const t = this.trip(s); return t?.from > this.day(now) ? { ...s, breaks: s.breaks.filter(b => b !== t) } : s; }

  /** The first day a new request would cover: today, or the first one that isn't solved or already off. */
  careFrom(s, now) {
    let day = this.day(now);
    while (s.doneDays.includes(day) || this.breakOn(s, day)?.why === 'CARE') day = addDays(day, 1);
    return day;
  }
  /** More days can be asked for once the ones already agreed to are nearly over. */
  canAskCare(s, now) { return this.careFrom(s, now) <= addDays(this.day(now), 2); }

  /** Days off someone without a partner can still take, counting those a partner agreed to. */
  aloneLeft(s, now) { return Math.max(0, ALONE - this.careTaken(s, now)); }
  takeAlone(s, days, now) {
    const n = Math.min(days, this.aloneLeft(s, now));
    return n < 1 || !this.canAskCare(s, now) ? s : this.takeCare(s, this.careFrom(s, now), n);
  }

  /**
   * A partner said yes. Counts from the day it was asked for, so a late answer still saves the streak.
   * Days that follow on from others off join them, so they end together. Safe to call twice.
   */
  takeCare(s, from, days) {
    const to = addDays(from, Math.min(LONGEST_CARE, Math.max(1, days)) - 1);
    if (Array.from({ length: daysBetween(from, to) + 1 }, (_, i) => this.breakOn(s, addDays(from, i))).every(b => b?.why === 'CARE')) return s;
    const before = s.breaks.find(b => b.why === 'CARE' && b.to === addDays(from, -1));
    return { ...s, breaks: [...s.breaks.filter(b => b !== before), { from: before?.from ?? from, to, why: 'CARE', packed: 0 }] };
  }
  /** Days off agreed to in the last 30 days, shown to the partner who decides. */
  careTaken(s, now) {
    const since = addDays(this.day(now), -29), days = new Set();
    for (const b of s.breaks) if (b.why === 'CARE') for (let d = b.from; d <= b.to; d = addDays(d, 1)) if (d >= since) days.add(d);
    return days.size;
  }

  /** Back early: today counts again, and a trip costs only the days that were used. */
  endBreak(s, now) {
    const b = this.breakToday(s, now), yesterday = addDays(this.day(now), -1);
    return b ? { ...s, breaks: s.breaks.flatMap(x => x !== b ? [x] : x.from > yesterday ? [] : [{ ...x, to: yesterday }]) } : s;
  }

  /** Days solved without ever missing two in a row. One missed day does not reset it, and breaks are stepped over. */
  streak(s, now) {
    let day = this.day(now), count = 0, misses = s.doneDays.includes(day) ? 0 : -1; // Today is still open, so it is not a miss yet.
    for (;; day = addDays(day, -1)) {
      if (s.doneDays.includes(day)) { count++; misses = 0; } else if (!this.breakOn(s, day) && ++misses >= 2) return count;
    }
  }
}
