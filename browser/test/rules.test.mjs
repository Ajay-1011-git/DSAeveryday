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
