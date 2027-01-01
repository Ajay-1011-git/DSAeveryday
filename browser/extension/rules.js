// Every decision about locking, the same as in the Android app's Rules.kt, with no browser code, so it can be tested.
// Trips and days off live only in the app. Times are in seconds since 1970, days are text like 2027-01-01.

export const WEEKLY_REDOS = 2, WEEKLY_PASSES = 2, PASS_MINUTES = 15;

export const FRESH = { solved: {}, credits: [], doneDays: [], last: 0, passes: [], passUntil: 0, skipped: [] };

const two = n => String(n).padStart(2, '0');
const write = d => `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`;
const read = day => { const [y, m, d] = day.split('-').map(Number); return new Date(y, m - 1, d); };
export const addDays = (day, n) => { const d = read(day); d.setDate(d.getDate() + n); return write(d); };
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
      if (s.credits.filter(c => c.day === day).length >= this.goal && !s.doneDays.includes(day)) s.doneDays.push(day);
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
  leftToday(s, now) { return this.done(s, now) ? 0 : Math.max(1, this.goal - this.solvedToday(s, now)); }
  onPass(s, now) { return now < s.passUntil; }
  locked(s, now) { return !this.done(s, now) && !this.onPass(s, now); }

  passesLeft(s, now) { return Math.max(0, WEEKLY_PASSES - s.passes.filter(d => week(d) === week(this.day(now))).length); }
  usePass(s, now) {
    return !this.locked(s, now) || !this.passesLeft(s, now) ? s
      : { ...s, passes: [...s.passes, this.day(now)], passUntil: now + PASS_MINUTES * 60 };
  }
}
