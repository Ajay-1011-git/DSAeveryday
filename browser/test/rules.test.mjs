// The same cases as the app's RulesTest and GoalTest. Run with: node --test browser/test/*.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { Rules, Goal, FRESH, nextDay } from '../extension/rules.js';

process.env.TZ = 'Asia/Kolkata';
const { equal, deepEqual, ok } = assert;
const list = [...'abcdef'].map(slug => ({ slug, premium: slug === 'b' }));
const rules = new Rules(list);
// 2026-12-28 is a Monday.
const at = (day, hour, min = 0) => new Date(2026, 11, day, hour, min).getTime() / 1000;
const sub = (slug, time) => ({ slug, time });
const started = { ...FRESH, last: 1 };
const on = d => `2026-12-${String(d).padStart(2, '0')}`;

test('starts locked', () => ok(rules.locked(FRESH, at(28, 9))));
test('a new problem unlocks until the next morning', () => {
  const s = rules.apply(started, [sub('a', at(28, 10))], at(28, 11));
  ok(!rules.locked(s, at(28, 23))); ok(!rules.locked(s, at(29, 5, 59))); ok(rules.locked(s, at(29, 6)));
  equal(nextDay(at(29, 5, 59), 6), at(29, 6)); equal(nextDay(at(28, 6), 6), at(29, 6));
});
test('solving after midnight counts for the evening before', () => {
  const s = rules.apply(started, [sub('a', at(29, 1))], at(29, 1, 5));
  deepEqual(s.doneDays, [on(28)]); ok(rules.locked(s, at(29, 6)));
});
test('a problem outside the list does not unlock', () => ok(rules.locked(rules.apply(started, [sub('zzz', at(28, 10))], at(28, 11)), at(28, 11))));
test('the first check imports old solves without unlocking', () => {
  const s = rules.apply(FRESH, [sub('a', at(20, 10))], at(28, 9));
  ok('a' in s.solved); ok(rules.locked(s, at(28, 9))); equal(s.credits.length, 0);
});
test('an empty first check is remembered as one', () => {
  const s = rules.apply(FRESH, [], at(27, 9));
  ok(rules.apply(s, [sub('a', at(27, 12))], at(28, 9)).doneDays.includes(on(27)));
});
test('checking twice changes nothing', () => {
  const subs = [sub('a', at(28, 10))], once = rules.apply(started, subs, at(28, 11));
  deepEqual(rules.apply(once, subs, at(28, 12)), once);
});
test('resubmitting the same day counts once', () => {
  const two = new Rules(list, { goal: 2 });
  const s = two.apply(started, [sub('a', at(28, 10)), sub('a', at(28, 11))], at(28, 12));
  equal(two.leftToday(s, at(28, 12)), 1); ok(two.locked(s, at(28, 12)));
});
test('only two repeats count per week', () => {
  let s = { ...started, solved: { a: at(1, 10) } };
  for (const d of [28, 29, 30]) s = rules.apply(s, [sub('a', at(d, 10))], at(d, 11));
  deepEqual(s.doneDays, [on(28), on(29)]);
  equal(rules.redosLeft(s, on(30)), 0); equal(rules.redosLeft(s, '2027-01-04'), 2);
});
test('a pass opens everything for 15 minutes, twice a week', () => {
  let s = rules.usePass(started, at(28, 10));
  ok(!rules.locked(s, at(28, 10, 14))); ok(rules.locked(s, at(28, 10, 15)));
  equal(rules.usePass(s, at(28, 10, 5)), s, 'not wasted while one is running');
  s = rules.usePass(s, at(29, 10));
  equal(rules.passesLeft(s, at(30, 10)), 0); equal(rules.usePass(s, at(30, 10)), s);
  equal(rules.passesLeft(s, at(28, 10) + 7 * 86400), 2);
});
test('Premium problems are not suggested', () => {
  const s = { ...started, solved: { a: 1 } };
  equal(rules.next(s).slug, 'c'); equal(new Rules(list, { premium: true }).next(s).slug, 'b');
});
test('skipping suggests the next problem but stays locked', () => {
  const s = rules.skip(started);
  equal(rules.next(s).slug, 'c'); ok(rules.locked(s, at(28, 10))); equal(rules.leftToday(s, at(28, 10)), 1);
});
test('skipped problems come back in order when nothing else is left', () => {
  const s = rules.skip(rules.skip({ ...started, solved: { d: 1, e: 1, f: 1 } }));
  equal(rules.next(s).slug, 'a'); equal(rules.next(rules.skip(s)).slug, 'c');
});
test('the last problem cannot be skipped', () => {
  ok(rules.canSkip(started)); ok(!rules.canSkip({ ...started, solved: { a: 1, c: 1, d: 1, e: 1 } }));
});
test('a goal of four needs four, and extras still count', () => {
  const four = new Rules(list, { goal: 4 }); let s = started;
  'acd'.split('').forEach((x, i) => s = four.apply(s, [sub(x, at(28, 9 + i))], at(28, 9 + i)));
  ok(four.locked(s, at(28, 12))); equal(four.leftToday(s, at(28, 12)), 1);
  s = four.apply(s, [sub('e', at(28, 13))], at(28, 13)); ok(!four.locked(s, at(28, 13)));
  s = four.apply(s, [sub('f', at(28, 14))], at(28, 14)); equal(Object.keys(s.solved).length, 5);
});
test('repeats are unlimited when nothing new is left', () => {
  let s = { ...started, solved: Object.fromEntries(rules.available().map(p => [p.slug, 1])) };
  for (let d = 28; d < 32; d++) s = rules.apply(s, [sub('a', at(d, 10))], at(d, 11));
  equal(s.doneDays.length, 4);
});
test('raising the goal after finishing does not lock today again', () => {
  const s = rules.apply(started, [sub('a', at(28, 10))], at(28, 11));
  ok(!new Rules(list, { goal: 3 }).locked(s, at(28, 12)));
});
test('switching lists counts today’s solve once', () => {
  const s = rules.apply(started, [sub('a', at(28, 10))], at(28, 11));
  const again = rules.apply({ ...s, last: 0 }, [sub('a', at(28, 10))], at(28, 12));
  equal(again.credits.length, 1); ok(!rules.locked(again, at(28, 12)));
});
test('the goal', () => {
  const g = Goal.change({ now: 3 }, 1, on(28), false);
  deepEqual([Goal.on(g, on(28)), Goal.on(g, on(29)), Goal.chosen(g)], [3, 1, 1]);
  equal(Goal.on(Goal.change({ now: 3 }, 4, on(28), false), on(28)), 4);
  equal(Goal.on(Goal.change({ now: 3 }, 1, on(28), true), on(28)), 1);
  deepEqual(Goal.change(g, 3, on(28), false), { now: 3 });
  const h = Goal.change(Goal.change({ now: 4 }, 2, on(28), false), 1, on(29), false);
  deepEqual([Goal.on(h, on(29)), Goal.on(h, on(30))], [2, 1]);
});

test('the problem lists are the app’s', () => {
  for (const n of [150, 250]) {
    const mine = readFileSync(new URL(`../extension/lists/neetcode${n}.tsv`, import.meta.url), 'utf8');
    equal(mine, readFileSync(new URL(`../../app/src/main/res/raw/neetcode${n}.tsv`, import.meta.url), 'utf8'));
    equal(mine.trim().split('\n').length, n);
  }
});

// The same cases as the app's BreaksTest, in January 2027.
const many = Array.from({ length: 60 }, (_, i) => ({ slug: `p${i + 1}` })), of = goal => new Rules(many, { goal }), r = of(3);
const jan = d => `2027-01-${String(d).padStart(2, '0')}`, on27 = (d, hour = 12) => new Date(2027, 0, d, hour).getTime() / 1000;
let next = 1;
const solve = (s, n, d, by = r) => by.apply(s, Array.from({ length: n }, () => sub(`p${next}`, on27(d) + next++)), on27(d, 13));

test('a trip opens the sites only on its own days', () => {
  const s = r.planTrip(started, jan(5), jan(7), on27(4));
  deepEqual([[4, 12], [5, 5], [5, 6], [8, 5], [8, 6]].map(([d, h]) => r.locked(s, on27(d, h))), [true, true, false, false, true]);
  equal(r.planTrip(started, jan(4), jan(7), on27(4)), started, 'not today');
  equal(r.trip(r.planTrip(started, jan(5), jan(30), on27(4))).to, jan(18), 'two weeks at most');
});
test('problems beyond the goal pack the trip', () => {
  let s = solve(r.planTrip(started, jan(6), jan(8), on27(4)), 3, 4); equal(r.owed(s), 3);
  s = solve(s, 2, 4); equal(r.owed(s), 1); s = solve(s, 4, 5); equal(r.owed(s), 0); equal(r.goalFor(s, jan(9)), 3);
});
test('what wasn’t packed is made up one a day, never more than four', () => {
  let s = r.planTrip(started, jan(5), jan(6), on27(4)); equal(r.leftToday(s, on27(7)), 4);
  s = solve(s, 3, 7); ok(r.locked(s, on27(7))); s = solve(s, 1, 7); ok(!r.locked(s, on27(7))); equal(r.owed(s), 1);
  s = solve(s, 4, 8); equal(r.owed(s), 0); equal(r.leftToday(s, on27(9)), 3);
  const four = of(4); let f = four.planTrip(started, jan(5), jan(6), on27(4)); equal(four.leftToday(f, on27(7)), 4);
  f = solve(solve(f, 4, 7, four), 4, 8, four); equal(four.owed(f), 0);
  equal(r.owed(solve(r.planTrip(started, jan(5), jan(7), on27(4)), 2, 6)), 1, 'solved while away');
});
test('checking twice packs once', () => {
  const s = r.planTrip(started, jan(6), jan(9), on27(4)), subs = Array.from({ length: 5 }, (_, i) => sub(`p${i + 1}`, on27(4) + i));
  const once = r.apply(s, subs, on27(4, 13)); equal(r.trip(once).packed, 2); deepEqual(r.apply({ ...once, last: 1 }, subs, on27(4, 13)), once);
});
test('coming back early, changing and cancelling a trip', () => {
  const s = r.endBreak(r.planTrip(started, jan(5), jan(9), on27(4)), on27(7)); equal(r.owed(s), 2); ok(r.locked(s, on27(7)));
  equal(r.trip(r.endBreak(r.planTrip(started, jan(5), jan(9), on27(4)), on27(5))), null);
  const one = r.planTrip(started, jan(5), jan(5), on27(4)); ok(!r.canPlanTrip(one, on27(5))); ok(!r.canPlanTrip(one, on27(6))); ok(r.canPlanTrip(solve(one, 4, 6), on27(6)));
  const moved = r.planTrip(solve(r.planTrip(started, jan(8), jan(10), on27(4)), 5, 4), jan(9), jan(12), on27(5));
  equal(moved.breaks.length, 1); equal(r.owed(moved), 2); equal(r.cancelTrip(moved, on27(5)).breaks.length, 0);
});
test('days off open the sites, cost nothing, and ask for one after', () => {
  let s = r.takeCare(started, jan(4), 2);
  ok(!r.locked(s, on27(4))); equal(r.leftToday(s, on27(5)), 0); equal(r.owed(s), 0); ok(r.locked(s, on27(6))); equal(r.leftToday(s, on27(6)), 1);
  s = solve(s, 1, 6); ok(!r.locked(s, on27(6))); equal(r.leftToday(s, on27(7)), 3);
  const long = r.takeCare(started, jan(4), 50); equal(long.breaks[0].to, jan(8)); equal(r.takeCare(long, jan(4), 50), long);
});
test('where a request starts, and when to ask again', () => {
  equal(r.careFrom(started, on27(4)), jan(4)); equal(r.careFrom(solve(started, 3, 4), on27(4)), jan(5)); equal(r.careFrom(r.takeCare(started, jan(4), 3), on27(5)), jan(7));
  const s = r.takeCare(started, jan(4), 5); ok(!r.canAskCare(s, on27(4))); ok(r.canAskCare(s, on27(7)));
  const t = r.takeCare(r.takeCare(started, jan(1), 3), jan(20), 2); equal(r.careTaken(t, on27(20)), 5); equal(r.careTaken(t, on27(31)), 4);
});
test('the streak steps over breaks', () => {
  const s = solve(solve(started, 3, 1), 3, 2); equal(r.streak(s, on27(6)), 0);
  const cared = r.takeCare(s, jan(3), 3); equal(r.streak(cared, on27(6)), 2); equal(r.streak(solve(cared, 1, 6), on27(6)), 3);
  equal(r.streak(r.planTrip(solve(solve(started, 3, 3), 3, 4), jan(5), jan(12), on27(4)), on27(13)), 2);
  const days = (...d) => ({ ...started, doneDays: d.map(on) });
  deepEqual([days(), days(25, 26, 28), days(26, 27), days(26), days(25), days(24, 25, 28)].map(x => rules.streak(x, at(28, 10))), [0, 3, 2, 1, 0, 1]);
});
test('days off on a trip are free', () => {
  const s = r.takeCare(solve(r.planTrip(started, jan(5), jan(9), on27(4)), 3, 4), jan(6), 3);
  equal(r.breakToday(s, on27(7)).why, 'CARE'); equal(r.owed(s), 2); equal(r.breakToday(s, on27(9)).why, 'TRIP');
});
test('three days alone in any thirty', () => {
  let s = r.takeAlone(started, 2, on27(4)); ok(!r.locked(s, on27(5))); ok(r.locked(s, on27(6))); equal(r.aloneLeft(s, on27(6)), 1);
  s = r.takeAlone(s, 3, on27(6)); ok(!r.locked(s, on27(6))); ok(r.locked(s, on27(7))); equal(r.takeAlone(s, 1, on27(7)), s); equal(r.aloneLeft(s, on27(31)), 0);
  equal(r.aloneLeft(r.endBreak(r.takeAlone(started, 3, on27(4)), on27(5)), on27(5)), 2);
  equal(r.aloneLeft(r.takeCare(started, jan(4), 5), on27(9)), 0);
  equal(r.aloneLeft(s, on27(4) + 31 * 86400), 2);
});
test('added days off join the running ones and end with them', () => {
  const s = r.takeAlone(r.takeAlone(started, 2, on27(4)), 1, on27(5)); equal(s.breaks.length, 1); equal(s.breaks[0].to, jan(6)); equal(r.takeCare(s, jan(6), 1), s);
  const back = r.endBreak(s, on27(5)); ok(r.locked(back, on27(5)) && r.locked(back, on27(6)));
});
