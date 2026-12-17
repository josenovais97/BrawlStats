import assert from 'node:assert/strict';
import { test } from 'node:test';

import type { OwnedBrawler } from '@/lib/bubble-account';
import { buildPlan, stepsFor } from '@/lib/upgrade-plan';

const own = (id: number, over: Partial<OwnedBrawler> = {}): [number, OwnedBrawler] => [
  id,
  { id, power: 11, hypercharge: true, gadgets: [1], starPowers: [2], gears: [3, 4], ...over },
];

test('a finished brawler needs nothing; power is priced from the economy table', () => {
  assert.deepEqual(stepsFor(own(1)[1], null), []);
  const s = stepsFor(own(1, { power: 9 })[1], null);
  assert.deepEqual(s, [{ kind: 'power', coins: 1875 + 2800, powerPoints: 890 + 1440, value: 9 }]);
});

test('missing items are priced; unknown items are not counted as missing', () => {
  const s = stepsFor(own(1, { gadgets: [], starPowers: [], gears: [5] })[1], null);
  assert.deepEqual(s.map((x) => [x.kind, x.coins]), [['gadget', 1000], ['starPower', 2000], ['gears', 1000]]);
  assert.deepEqual(stepsFor({ id: 1, power: 11, hypercharge: true }, null), []);
});

test('the hypercharge only where owners measurably win more', () => {
  const o = own(1, { hypercharge: false })[1];
  assert.deepEqual(stepsFor(o, null), []);
  assert.deepEqual(stepsFor(o, 0.004), []);
  assert.deepEqual(stepsFor(o, 0.03).map((x) => x.kind), ['hyperCharge']);
});

test('strongest tier first, cheapest first inside it; unowned and lower tiers left out', () => {
  const entries = [
    { brawlerId: 1, tier: 'S' as const, metaScore: 0.9 },
    { brawlerId: 2, tier: 'S' as const, metaScore: 0.8 },
    { brawlerId: 3, tier: 'A' as const, metaScore: 0.7 },
    { brawlerId: 4, tier: 'A' as const, metaScore: 0.6 },
    { brawlerId: 5, tier: 'A' as const, metaScore: 0.6 },
    { brawlerId: 6, tier: 'A' as const, metaScore: 0.6 },
    { brawlerId: 7, tier: 'B' as const, metaScore: 0.5 },
  ];
  const owned = new Map([
    own(1, { power: 7 }),
    own(2, { power: 10 }),
    own(3, { gadgets: [] }),
    own(4),
    own(7, { power: 1 }),
  ]);
  const plan = buildPlan(entries, owned, []);
  assert.deepEqual(plan.items.map((i) => i.brawlerId), [2, 1, 3]);
  assert.equal(plan.coins, 2800 + (800 + 1250 + 1875 + 2800) + 1000);
  assert.equal(plan.powerPoints, 1440 + (340 + 550 + 890 + 1440));
});

test('B tier joins when S and A are fewer than six', () => {
  const entries = [
    { brawlerId: 1, tier: 'S' as const, metaScore: 0.9 },
    { brawlerId: 7, tier: 'B' as const, metaScore: 0.5 },
    { brawlerId: 8, tier: 'C' as const, metaScore: 0.4 },
  ];
  const owned = new Map([own(7, { power: 10 }), own(8, { power: 10 })]);
  assert.deepEqual(buildPlan(entries, owned, []).items.map((i) => i.brawlerId), [7]);
});
