import assert from 'node:assert/strict';
import { test } from 'node:test';

import { brawlerLevels, frameMarkup, LEVEL_TIERS, levelOf, tierOf, winsFor } from '@/lib/brawler-levels';

test('the levels are the app’s (Levels.kt)', () => {
  // Wins -> level, as the app counts them.
  const app: [number, number][] = [
    [0, 0], [1, 1], [2, 2], [4, 3], [5, 4], [8, 5], [10, 5], [11, 6], [30, 10], [37, 10], [38, 11], [53, 12], [63, 13], [80, 15], [97, 16], [169, 19], [180, 20], [209, 20], [210, 21], [300, 24],
  ];
  for (const [wins, level] of app) assert.equal(levelOf(wins), level, `${wins} wins`);
  for (let l = 1; l < 60; l++) {
    assert.equal(levelOf(winsFor(l)), l);
    assert.equal(levelOf(winsFor(l + 1) - 1), l);
  }
});

test('a frame for each metal, at 1, 5, 10 and 15', () => {
  assert.equal(tierOf(0), null);
  assert.deepEqual([1, 4, 5, 9, 10, 14, 15, 80].map((l) => tierOf(l)?.id), ['bronze', 'bronze', 'silver', 'silver', 'gold', 'gold', 'diamond', 'diamond']);
  for (const t of LEVEL_TIERS) {
    const svg = frameMarkup(t, 'x');
    assert.doesNotMatch(svg, /NaN|undefined/);
    // Every gradient it paints with is in it.
    for (const [, id] of svg.matchAll(/url\(#([a-z-]+)\)/g)) assert.ok(svg.includes(`id="${id}"`), id);
  }
});

test('seasons of one brawler add up, and one never won with is left out', () => {
  const list = brawlerLevels([
    { brawlerId: 1, games: 20, wins: 12 },
    { brawlerId: 2, games: 9, wins: 0 },
    { brawlerId: 1, games: 40, wins: 20 },
    { brawlerId: 3, games: 3, wins: 2 },
  ]);
  assert.deepEqual(list.map((l) => [l.brawlerId, l.wins, l.level]), [[1, 32, 10], [3, 2, 2]]);
  assert.equal(list[0].next, 38);
  assert.equal(list[0].share, 2 / 8);
});
