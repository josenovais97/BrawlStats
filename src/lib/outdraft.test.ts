import assert from 'node:assert/strict';
import { test } from 'node:test';

import { OUTDRAFT_RANKS, outdraftEdges, outdraftMap } from './outdraft';

test('the opponents are the ranks with a draft', () => {
  assert.deepEqual(OUTDRAFT_RANKS.map((r) => r.slug), ['mythic', 'legendary', 'masters']);
});

test('a board is the map’s own brawlers, filled with the rank’s most played', () => {
  const map = outdraftMap(
    {
      mode: 'bounty',
      mapName: 'Hideout',
      picks: [
        { brawlerId: 1, score: 0.5214, decidedSampleSize: 40 },
        { brawlerId: 2, score: 0.49, decidedSampleSize: 900 },
      ],
    },
    [{ brawlerId: 2, rate: 0.4 }, { brawlerId: 3, rate: 0.5 }, { brawlerId: 4, rate: 0.51 }],
    4,
  );
  assert.deepEqual(map, { m: 'bounty', k: 'Hideout', pool: [2, 1, 3, 4], rate: [490, 521, 500, 510] });
});

test('a map without enough brawlers is left out', () => {
  assert.equal(outdraftMap({ mode: 'heist', mapName: 'Safe Zone', picks: [] }, [{ brawlerId: 1, rate: 0.5 }], 4), null);
});

test('edges read row against column and shrink with few games', () => {
  const reads = new Map([
    [1, new Map([[2, { edge: 0.06, decidedSampleSize: 15_000 }]])],
    [2, new Map([[1, { edge: -0.06, decidedSampleSize: 150 }]])],
  ]);
  const edges = outdraftEdges([1, 2], (id) => reads.get(id) ?? new Map());
  assert.deepEqual(edges, [[0, -30], [59, 0]]);
});
