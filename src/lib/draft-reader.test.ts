import assert from 'node:assert/strict';
import { test } from 'node:test';

import { correctedSlot, mergeReading, parsePayload, type ReaderPayload } from '@/lib/draft-reader';

const A = 16000001;
const B = 16000002;
const C = 16000003;
const D = 16000004;
const E = 16000005;
const F = 16000006;
const G = 16000007;

const payload = (over: Partial<ReaderPayload> = {}): ReaderPayload => ({
  v: 1,
  run: 'r1',
  status: 'draft',
  draft: 1,
  seq: 1,
  bans: [null, null, null, null, null, null],
  allies: [null, null, null],
  enemies: [null, null, null],
  self: null,
  mode: null,
  map: null,
  covered: false,
  progress: 100,
  app: true,
  ...over,
});

const empty = { bans: [], allies: [], enemies: [], mine: null };

test('a payload is checked: junk ids become empty slots', () => {
  const p = parsePayload({ status: 'draft', draft: 2, bans: [A, 'x', 5, null], allies: [B], enemies: [], self: 7 });
  assert.ok(p);
  assert.deepEqual(p.bans, [A, null, null, null, null, null]);
  assert.deepEqual(p.allies, [B, null, null]);
  assert.equal(p.self, null);
  assert.equal(parsePayload({ draft: 'x' }), null);
});

test('a reading fills the board; the own card is the pick, not a teammate', () => {
  const { board } = mergeReading(empty, null, payload({ bans: [A, B, null, C, null, null], allies: [D, E, F], self: 1, enemies: [G, null, null] }));
  assert.deepEqual(board, { bans: [A, B, C], allies: [D, F], enemies: [G], mine: E });
});

test('what the player entered by hand stays; what the reader read is replaced', () => {
  const first = mergeReading(empty, null, payload({ bans: [A, null, null, null, null, null] }));
  // The player adds a ban the reader could not read, and tries a pick.
  const edited = { ...first.board, bans: [...first.board.bans, B], mine: G };
  const second = mergeReading(edited, first.part, payload({ seq: 2, bans: [A, null, null, C, null, null] }));
  assert.deepEqual(second.board.bans, [A, C, B]);
  assert.equal(second.board.mine, G);
});

test('the screen wins over a hand entry in another strip', () => {
  const board = { bans: [], allies: [], enemies: [A], mine: null };
  const { board: next } = mergeReading(board, null, payload({ bans: [A, null, null, null, null, null] }));
  assert.deepEqual(next.bans, [A]);
  assert.deepEqual(next.enemies, []);
});

test('a new draft number starts from an empty board', () => {
  const first = mergeReading(empty, null, payload({ bans: [A, B, null, null, null, null], enemies: [C, null, null] }));
  const hand = { ...first.board, allies: [D] };
  const next = mergeReading(hand, first.part, payload({ draft: 2, bans: [E, null, null, null, null, null] }));
  assert.equal(next.reset, true);
  assert.deepEqual(next.board, { bans: [E], allies: [], enemies: [], mine: null });
});

test('a correction is learned only when one slot of that strip is open', () => {
  assert.equal(correctedSlot(payload({ enemies: [A, null, B] }), 'enemies'), 1);
  assert.equal(correctedSlot(payload({ enemies: [A, null, null] }), 'enemies'), null);
  // The own card is not a teammate slot to correct.
  assert.equal(correctedSlot(payload({ allies: [A, null, null], self: 2 }), 'allies'), 1);
  assert.equal(correctedSlot(payload({ status: 'waiting', enemies: [A, null, B] }), 'enemies'), null);
  assert.equal(correctedSlot(payload({ allies: [A, null, B] }), 'allies'), null);
  // Read wrong, taken off by the player: that slot is the one corrected.
  assert.equal(correctedSlot(payload({ enemies: [A, C, B] }), 'enemies', new Set([C])), 1);
});

test('what the player took off the board is not put back', () => {
  const first = mergeReading(empty, null, payload({ bans: [A, B, null, null, null, null] }));
  const removed = { ...first.board, bans: [B] };
  const next = mergeReading(removed, first.part, payload({ seq: 2, bans: [A, B, C, null, null, null] }), new Set([A]));
  assert.deepEqual(next.board.bans, [B, C]);
});

test('the same draft number in a new run is a new draft; draft 0 clears nothing', () => {
  const first = mergeReading(empty, null, payload({ bans: [A, null, null, null, null, null] }));
  const hand = { ...first.board, enemies: [B] };
  const idle = mergeReading(hand, first.part, payload({ run: 'r2', draft: 0, status: 'waiting' }));
  assert.equal(idle.reset, false);
  assert.deepEqual(idle.board, hand);
  const again = mergeReading(idle.board, idle.part, payload({ run: 'r2', draft: 1, bans: [C, null, null, null, null, null] }));
  assert.equal(again.reset, true);
  assert.deepEqual(again.board, { bans: [C], allies: [], enemies: [], mine: null });
});
