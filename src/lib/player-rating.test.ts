import assert from 'node:assert/strict';
import { test } from 'node:test';

import { RATING_STATS, placeOn, poolSize, rate, ratingBand, ratingScale, ratingValues, scoreOf, sinceDayIn, type RatingSums } from '@/lib/player-rating';
import { RANK_ELO_FLOORS } from '@/lib/ranked-elo';

/** An average player over `games` games, changed by `over`. */
const player = (over: Partial<RatingSums> = {}): RatingSums => ({
  games: 100, kills: 400, xKills: 400, deaths: 300, xDeaths: 300, damage: 1_000_000, xDamage: 1_000_000, stars: 17, xStars: 17, decided: 100, won: 50, pool: 8, ...over,
});

/** 201 players from half to one and a half of average at everything. */
const crowd = Array.from({ length: 201 }, (_, i) => {
  const k = 0.5 + i / 200;
  return player({ kills: 400 * k, damage: 1_000_000 * k, deaths: 300 / k, stars: 17 * k, won: 50 * k, pool: 8 * k });
});
const scale = ratingScale(crowd);

test('an average player is in the middle of every stat', () => {
  const r = rate(player(), scale, 3750);
  // The middle of Diamond, 65 to 71.
  for (const s of RATING_STATS) assert.ok(Math.abs(r.stats[s].score - 68) <= 1, `${s} ${r.stats[s].score}`);
  assert.equal(r.type, 'complete');
});

test('fewer deaths is more survival, and the stat that stands out names the card', () => {
  const r = rate(player({ deaths: 200 }), scale, 3500);
  assert.ok(r.stats.survival.score > r.stats.kills.score + 10, String(r.stats.survival.score));
  assert.equal(r.type, 'survival');
});

test('a handful of games stays near the middle', () => {
  // Five games at double the kills is luck; a hundred is not.
  const few = ratingValues(player({ games: 5, kills: 40, xKills: 20 })).kills;
  const many = ratingValues(player({ kills: 800 })).kills;
  assert.ok(few < 1.4 && many > 1.85, `${few} ${many}`);
});

const superb = player({ kills: 4000, damage: 9_000_000, deaths: 1, stars: 100, won: 100, pool: 60 });
const poor = player({ kills: 10, damage: 1000, deaths: 3000, stars: 0, won: 0, pool: 1 });

test('no card of a lower rank is as good as one of a higher rank', () => {
  const floors = RANK_ELO_FLOORS.filter((_, i) => i % 3 === 0).map(([, floor]) => floor);
  for (let r = 1; r < floors.length; r++) {
    const below = rate(superb, scale, floors[r] - 1).overall;
    const above = rate(poor, scale, floors[r]).overall;
    assert.ok(below < above, `${RANK_ELO_FLOORS[r * 3][0]}: ${below} below, ${above} above`);
  }
  // The card that started this: a Gold smurf against the weakest Masters.
  assert.ok(rate(superb, scale, 2900).overall <= 64);
  assert.ok(rate(poor, scale, 8250).overall >= 87);
});

test('inside a rank both the climb and the stats move the card', () => {
  assert.ok(rate(player(), scale, 8000).overall > rate(player(), scale, 6050).overall);
  assert.ok(rate(superb, scale, 7000).overall > rate(poor, scale, 7000).overall + 2);
  assert.equal(rate(superb, scale, 12_600).overall, 99);
  assert.equal(rate(poor, scale, null).overall, 40);
});

test('the bands cover 40 to 99 without a gap', () => {
  const bands = RANK_ELO_FLOORS.filter((_, i) => i % 3 === 0).map(([, floor]) => ratingBand(floor));
  assert.equal(bands[0].from, 40);
  assert.equal(bands[7].to, 99);
  for (let i = 1; i < bands.length; i++) assert.equal(bands[i].from, bands[i - 1].to + 1);
  assert.deepEqual(ratingBand(2250), { rank: 2, from: 57, to: 64, progress: 0.5 });
});

test('with ranks in the scale, a Gold kill score stands below the same one at Masters', () => {
  const both = ratingScale(crowd.map((p, i) => ({ ...p, elo: i % 2 ? 2000 : 9000 })));
  assert.equal(both.players, crowd.length);
  const gold = rate(player(), both, 2000).stats.kills;
  const masters = rate(player(), both, 9000).stats.kills;
  assert.ok(gold.place < 0.5 && masters.place > 0.5, `${gold.place} ${masters.place}`);
});

test('places and pools', () => {
  assert.equal(placeOn(scale.pool, 0), 0);
  assert.equal(placeOn(scale.pool, 999), 1);
  assert.equal(scoreOf(0), 40);
  assert.equal(scoreOf(1), 99);
  assert.equal(poolSize([20]), 1);
  assert.ok(Math.abs(poolSize([5, 5, 5, 5]) - 4) < 1e-9);
  assert.ok(poolSize([97, 1, 1, 1]) < 1.3);
});

test('a comparison starts inside the window and never in the future', () => {
  assert.equal(sinceDayIn('2026-12-29', '2026-12-03', '2026-12-30'), '2026-12-29');
  assert.equal(sinceDayIn('2026-12-30', '2026-12-03', '2026-12-30'), '2026-12-30');
  assert.equal(sinceDayIn('2026-11-01', '2026-12-03', '2026-12-30'), '2026-12-03', 'before the window: the window');
  assert.equal(sinceDayIn('2026-12-31', '2026-12-03', '2026-12-30'), '2026-12-03', 'in the future: the window');
  assert.equal(sinceDayIn('29/12/2026', '2026-12-03', '2026-12-30'), '2026-12-03');
  assert.equal(sinceDayIn(null, '2026-12-03', '2026-12-30'), '2026-12-03');
});
