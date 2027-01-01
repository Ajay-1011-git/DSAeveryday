// The same cases as the app's SharedTest.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { merge, read, write, newCode, cleanCode, showCode } from '../extension/share.js';

const { equal, deepEqual, ok } = assert, day = d => `2027-01-0${d}`;
const trip = { from: day(5), to: day(7), why: 'TRIP', packed: 0 }, care = { from: day(2), to: day(4), why: 'CARE', packed: 0 };
const base = {
  state: { solved: { a: 10, b: 20 }, credits: [{ day: day(1), slug: 'a', redo: false }], doneDays: [day(1)], last: 20, passes: [day(1)], passUntil: 0, skipped: ['c'], breaks: [trip] },
  username: 'asha', list: 'neetcode150', goals: { now: 3 }, dayStart: 6, premium: false, friendName: 'Asha', friendCode: 'ABCDEFGH', mine: null, refusedBy: null, refusedOn: null, firstPartner: 'p1', browser: true,
};
const state = (more, of = base) => ({ ...of, state: { ...of.state, ...more } }), both = (theirs, ours, from = base) => merge(theirs, ours, from), is = (a, b) => equal(write(a), write(b));

test('nothing new changes nothing', () => is(both(base, base), base));
test('a change on one side reaches the other', () => {
  const n = { ...state({ solved: { ...base.state.solved, d: 30 }, passUntil: 99, breaks: [trip, care] }), goals: { now: 4 }, username: 'bala' };
  is(both(n, base), n); is(both(base, n), n);
});
test('solutions found on both sides count once', () => {
  const c = slug => ({ day: day(2), slug, redo: false });
  const theirs = state({ solved: { a: 10, b: 20, d: 30 }, credits: [...base.state.credits, c('d')], doneDays: [day(1), day(2)], last: 30, breaks: [{ ...trip, packed: 1 }] });
  const ours = state({ solved: { a: 10, b: 20, d: 30, e: 40 }, credits: [...theirs.state.credits, c('e')], last: 40, breaks: [{ ...trip, packed: 2 }] }, theirs);
  is(both(theirs, ours), ours); is(both(ours, theirs), ours);
});
test('passes used on both sides both count', () => { const p = state({ passes: [day(1), day(1)] }); equal(both(p, p).state.passes.length, 3); });
test('different settings changed on each side are both kept', () => { const m = both({ ...base, goals: { now: 2 } }, { ...base, premium: true }); equal(m.goals.now, 2); ok(m.premium); });
test('a cancelled trip stays cancelled and a shortened one short', () => {
  equal(both(base, state({ breaks: [] })).state.breaks.length, 0);
  const short = state({ breaks: [{ ...trip, to: day(6), packed: 1 }] }); is(both(base, short), short); is(both(short, base), short);
});
test('days off approved on one side survive a trip planned on the other', () =>
  deepEqual(both(state({ breaks: [trip, care] }), state({ breaks: [{ ...trip, to: day(9) }] })).state.breaks, [care, { ...trip, to: day(9) }]));
test('a tick taken away by hand stays away', () => deepEqual(Object.keys(both(state({ solved: { a: 10, b: 20, d: 30 } }), state({ solved: { a: 10 } })).state.solved), ['a', 'd']));
test('an answered request is gone on both sides', () => {
  const mine = { id: 'p1', name: 'Priya', days: 3, from: day(2), taken: 0 }, waiting = { ...base, mine };
  equal(both({ ...waiting, mine: null }, waiting, waiting).mine, null); deepEqual(both(base, waiting).mine, mine);
});
test('writing and reading keeps everything', () => {
  const all = { ...state({ breaks: [trip, care] }), goals: { now: 3, later: 1, from: day(2) }, list: 'neetcode250', mine: { id: 'p1', name: 'Priya', days: 3, from: day(2), taken: 1 }, refusedBy: 'p1', refusedOn: day(1) };
  deepEqual(read(write(all)), all); deepEqual(read(write(base)), base);
});
test('codes', () => { const c = newCode(); ok(/^[A-HJ-KM-NP-Z2-9]{8}$/.test(c)); equal(cleanCode(showCode(c).toLowerCase()), c); equal(showCode('ABCDEFGH'), 'ABCD-EFGH'); });
