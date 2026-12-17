import assert from 'node:assert/strict';
import { test } from 'node:test';

import { upgradeWorth, type WorthRow } from '@/lib/upgrade-worth';

const row = (band: number, hc: boolean, players: number, wins: number, decided: number, extra: Partial<WorthRow> = {}): WorthRow => ({
  brawlerId: 1,
  band,
  hc,
  bg: false,
  bs: false,
  bh: false,
  players,
  wins,
  decided,
  ...extra,
});

test('owners and the rest are compared band by band, weighted as the owners are spread', () => {
  // Owners sit mostly in the high band, where everyone wins more: a plain
  // average would credit the hypercharge with that.
  const out = upgradeWorth([
    row(0, true, 100, 450, 1000),
    row(0, false, 300, 1350, 3000),
    row(3, true, 400, 6000, 10000),
    row(3, false, 100, 580, 1000),
  ]);
  const hc = out[1]?.hyperCharge;
  assert.ok(hc);
  // Band 0: 45% against 45%. Band 3: 60% against 58%. Weighted by owners' games (1,000 and 10,000).
  assert.equal(hc.withRate, Math.round(((1000 * 0.45 + 10000 * 0.6) / 11000) * 1000) / 1000);
  assert.equal(hc.withoutRate, Math.round(((1000 * 0.45 + 10000 * 0.58) / 11000) * 1000) / 1000);
  assert.equal(hc.delta, Math.round((hc.withRate - hc.withoutRate) * 1000) / 1000);
  assert.deepEqual(hc.players, { with: 500, without: 400 });
});

test('too few players or games on one side gives no answer', () => {
  assert.equal(upgradeWorth([row(0, true, 1000, 5000, 10000), row(0, false, 100, 500, 2000)])[1], undefined);
  // A band below the per-band floor is left out of the comparison altogether.
  assert.equal(upgradeWorth([row(0, true, 1000, 5000, 10000), row(0, false, 400, 90, 199)])[1], undefined);
});

test('the hypercharge Buffie is compared among hypercharge owners only', () => {
  const out = upgradeWorth([
    row(2, true, 300, 1100, 2000, { bh: true }),
    row(2, true, 300, 1000, 2000, { bh: false }),
    // Players without the hypercharge, who cannot have its Buffie: not counted.
    row(2, false, 900, 100, 3000),
  ]);
  assert.equal(out[1]?.buffieHyperCharge?.withRate, 0.55);
  assert.equal(out[1]?.buffieHyperCharge?.withoutRate, 0.5);
  assert.deepEqual(out[1]?.buffieHyperCharge?.players, { with: 300, without: 300 });
});
