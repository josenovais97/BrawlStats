import assert from 'node:assert/strict';
import { test } from 'node:test';

import { type CoachGame, coachGame, type CoachReads, parseCoachGame, redraftGame } from '@/lib/coach';
import type { CounterScore } from '@/lib/stats';

const id = (n: number) => 16_000_000 + n;

/** Rates on the map by brawler, and matchups as [brawler, other, points]. */
function reads(rates: Record<number, number>, duels: [number, number, number][] = [], pairs: [number, number, number][] = [], games = 2000): CoachReads {
  const score = (list: [number, number, number][]) => (ids: number[]) => {
    const out = new Map<number, CounterScore>();
    for (const b of Object.keys(rates).map((n) => id(Number(n)))) {
      const edges = ids.map((o) => (list.find(([x, y]) => id(x) === b && id(y) === o)?.[2] ?? 0) / 100);
      out.set(b, { brawlerId: b, winRate: 0.5, edge: edges.reduce((s, e) => s + e, 0) / Math.max(1, edges.length), decidedSampleSize: games });
    }
    return out;
  };
  return {
    mapForm: new Map(Object.entries(rates).map(([n, r]) => [id(Number(n)), { brawlerId: id(Number(n)), battles: 500, winRate: r, adjusted: r }])),
    overall: new Map(),
    against: score(duels),
    beside: score(pairs),
  };
}

const game = (over: Partial<CoachGame> = {}): CoachGame => ({
  map: 'Sneaky Fields',
  tier: 16,
  mine: [id(1), id(2), id(3)],
  theirs: [id(4), id(5), id(6)],
  bans: [id(7)],
  ...over,
});

const even = { 1: 0.5, 2: 0.5, 3: 0.5, 4: 0.5, 5: 0.5, 6: 0.5, 7: 0.7, 8: 0.5, 9: 0.5 };

test('an even draft is even, with nothing better to say', () => {
  const r = coachGame(game(), reads(even), null)!;
  assert.equal(r.chance, 50);
  assert.deepEqual(r.better, []);
  assert.equal(r.hard, null);
  assert.equal(r.ban, null);
});

test('a brawler stronger on the map is named, with what it would have made of the draft', () => {
  const r = coachGame(game(), reads({ ...even, 8: 0.6 }), null)!;
  assert.deepEqual(r.better.map((p) => p.id), [id(8)]);
  assert.equal(r.better[0].map, 60);
  assert.ok(r.better[0].chance > 55);
});

test('a counter is named with whom it beats', () => {
  const r = coachGame(game(), reads(even, [[9, 4, 12], [9, 5, 6], [4, 9, -12]]), null)!;
  assert.equal(r.better[0].id, id(9));
  assert.deepEqual(r.better[0].beats.map((b) => b.id), [id(4), id(5)]);
});

test('never one that was picked, banned or is not owned', () => {
  const strong = reads({ ...even, 8: 0.6, 9: 0.62 });
  assert.ok(coachGame(game(), strong, null)!.better.every((p) => p.id !== id(7)));
  assert.deepEqual(coachGame(game(), strong, new Set([id(1), id(8)]))!.better.map((p) => p.id), [id(8)]);
  assert.deepEqual(coachGame(game({ bans: [id(7), id(8), id(9)] }), strong, null)!.better, []);
});

test('a matchup nobody has played much is not a reason', () => {
  const r = coachGame(game(), reads(even, [[9, 4, 30]], [], 20), null)!;
  assert.deepEqual(r.better, []);
});

test('the enemy hardest on the pick, and the one worth a ban', () => {
  const r = coachGame(game(), reads({ ...even, 5: 0.58 }, [[1, 6, -8]]), null)!;
  assert.equal(r.hard?.id, id(6));
  assert.equal(r.ban?.id, id(5));
});

test('only threes are read', () => {
  assert.equal(coachGame(game({ mine: [id(1)] }), reads(even), null), null);
  assert.equal(coachGame(game({ theirs: [id(4), id(5), id(6), id(8), id(9)] }), reads(even), null), null);
});

test('a game out of the address', () => {
  assert.deepEqual(parseCoachGame("Belle's Rock~16~1,2,3~4,5,6~0,7"), {
    map: "Belle's Rock",
    tier: 16,
    mine: [id(1), id(2), id(3)],
    theirs: [id(4), id(5), id(6)],
    bans: [id(0), id(7)],
  });
  assert.deepEqual(parseCoachGame('Hideout~0~1,2,3~4,5,6~')?.bans, []);
  for (const bad of ['', 'Hideout', 'Hideout~16~1,2~4,5,6~', 'Hideout~99~1,2,3~4,5,6~', '~16~1,2,3~4,5,6~', 'Hideout~16~1,2,x~4,5,6~', 'H~16~1,2,3~4,5,6~-1'])
    assert.equal(parseCoachGame(bad), null, bad);
});

test('redraft: every free brawler for each of the three, at the coach’s own number', () => {
  const numbers = reads({ ...even, 8: 0.6 }, [[9, 4, 12], [9, 5, 6], [4, 9, -12]]);
  const coach = coachGame(game(), numbers, null)!;
  const r = redraftGame(game(), numbers, new Set([id(1), id(9)]))!;
  assert.equal(r.chance, coach.chance);
  assert.deepEqual(r.slots.map((s) => s.id), game().mine);
  // The player's own place: only a brawler they own. A team-mate's: any that was free.
  assert.deepEqual(r.slots[0].tries.map((t) => t.id), [id(9)]);
  assert.deepEqual(r.slots[1].tries.map((t) => t.id).sort(), [id(8), id(9)]);
  assert.deepEqual(r.slots[0].tries[0].b, [id(4), id(5)]);
  // The same swap, the same chance as the coach gives it.
  assert.equal(r.slots[0].tries[0].c, coach.better.find((p) => p.id === id(9))!.chance);
  assert.equal(r.slots[1].tries.find((t) => t.id === id(8))!.m, 60);
});
