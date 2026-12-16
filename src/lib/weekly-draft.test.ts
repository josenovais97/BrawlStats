import assert from 'node:assert/strict';
import { test } from 'node:test';

import { bubbleBans, hash, isOpenWeek, order, playDraft, weekOf, weeklyMaps, youFirst, type WeeklyBoard } from '@/lib/weekly-draft';

const WEEK = '2026-12-14';

/** Forty brawlers and five maps made of nothing but the hash, so the app's test (WeeklyTest.kt) can make the same ones. */
function madeBoard(): WeeklyBoard {
  const ids = Array.from({ length: 40 }, (_, i) => 16_000_000 + i);
  return {
    rank: 'mythic',
    ids,
    vs: ids.map((a) => ids.map((b) => (a === b ? 0 : (hash(`v|${a}|${b}`) % 81) - 40))),
    maps: [0, 1, 2, 3, 4].map((m) => {
      const pool = [...ids].sort((a, b) => hash(`p|${m}|${a}`) - hash(`p|${m}|${b}`)).slice(0, 24);
      return { m: `mode${m}`, k: `Map ${m}`, pool, rate: pool.map((id) => 455 + (hash(`r|${m}|${id}`) % 91)) };
    }),
  };
}

/** A player who bans and picks whatever stands first on the board. */
function plain(board: WeeklyBoard, map: number) {
  const pool = board.maps[map].pool;
  const banned = pool.slice(0, 3);
  const gone = new Set([...banned, ...bubbleBans(WEEK, board, map)]);
  // Their picks depend on the Bubble's, so try the open ones in order until the site accepts the draft.
  const picks: number[] = [];
  const open = pool.filter((id) => !gone.has(id));
  const walk = (from: number[]): number[] | null => {
    if (from.length === 3) return playDraft(WEEK, board, map, banned, from) ? from : null;
    for (const id of open) {
      if (from.includes(id)) continue;
      const found = walk([...from, id]);
      if (found) return found;
    }
    return null;
  };
  return { banned, picks: walk(picks)! };
}

test('a week runs from Monday to Sunday, UTC', () => {
  assert.equal(weekOf(new Date('2026-12-14T00:00:00Z')), '2026-12-14');
  assert.equal(weekOf(new Date('2026-12-20T23:59:59Z')), '2026-12-14');
  assert.equal(weekOf(new Date('2026-12-21T00:00:00Z')), '2026-12-21');
  assert.ok(isOpenWeek('2026-12-14', new Date('2026-12-21T05:00:00Z')));
  assert.ok(!isOpenWeek('2026-12-14', new Date('2026-12-21T07:00:00Z')));
  assert.ok(!isOpenWeek('2026-12-21', new Date('2026-12-20T20:00:00Z')));
});

test('five maps, the modes shared out, last week’s left for later', () => {
  const all = ['gem', 'gem', 'gem', 'ball', 'ball', 'heist', 'zone', 'ko', 'ko', 'bounty'].map((m, i) => ({ m, k: `${m} ${i}` }));
  const first = weeklyMaps(WEEK, all);
  assert.equal(new Set(first.map((m) => m.m)).size, 5);
  assert.deepEqual(weeklyMaps(WEEK, [...all].reverse()), first);
  // Two modes only: five maps all the same.
  const few = weeklyMaps(WEEK, all.slice(0, 5));
  assert.equal(new Set(few).size, 5);
  // Last week's are taken only for a mode that has no other.
  const next = weeklyMaps('2026-12-21', all, first.map((m) => m.k));
  assert.ok(next.filter((m) => first.includes(m)).length <= 2);
});

test('the order is Ranked’s, and the start changes hands', () => {
  assert.deepEqual(order(true), [true, false, false, true, true, false]);
  assert.deepEqual(order(false), [false, true, true, false, false, true]);
  assert.deepEqual([0, 1, 2, 3, 4].map(youFirst), [true, false, true, false, true]);
});

test('a draft played again gives the same points, and the ones the app counts', () => {
  const board = madeBoard();
  const played = [0, 1, 2, 3, 4].map((map) => {
    const { banned, picks } = plain(board, map);
    const a = playDraft(WEEK, board, map, banned, picks)!;
    assert.deepEqual(playDraft(WEEK, board, map, banned, picks), a);
    // Six picks and six bans, nobody twice.
    assert.equal(new Set([...picks, ...a.theirs, ...banned]).size, 9);
    assert.ok([...picks, ...a.theirs].every((id) => !a.banning.includes(id)));
    return [picks.map((id) => id - 16_000_000), a.theirs.map((id) => id - 16_000_000), a.points];
  });
  // Pinned: WeeklyTest.kt holds the same five.
  assert.deepEqual(played, PINNED);
});

test('what could not have happened is refused', () => {
  const board = madeBoard();
  const { banned, picks } = plain(board, 0);
  assert.equal(playDraft(WEEK, board, 5, banned, picks), null);
  assert.equal(playDraft(WEEK, board, 0, banned.slice(1), picks), null);
  assert.equal(playDraft(WEEK, board, 0, banned, [picks[0], picks[0], picks[1]]), null);
  assert.equal(playDraft(WEEK, board, 0, banned, [banned[0], picks[1], picks[2]]), null);
  assert.equal(playDraft(WEEK, board, 0, banned, [1, 2, 3]), null);
});

/** The player's picks, the Bubble's (ids less 16,000,000) and the points, map by map. */
const PINNED = [
  [[39, 24, 34], [21, 8, 26], 448],
  [[4, 10, 35], [0, 13, 27], 529],
  [[27, 26, 9], [3, 10, 11], 294],
  [[26, 1, 20], [24, 11, 12], 533],
  [[26, 25, 39], [11, 30, 32], 473],
];
