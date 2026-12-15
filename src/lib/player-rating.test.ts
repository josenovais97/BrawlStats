import assert from 'node:assert/strict';
import { test } from 'node:test';

import { RATING_STATS, placeOn, poolSize, rate, ratingScale, ratingValues, scoreOf, type RatingSums } from '@/lib/player-rating';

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
  const r = rate(player(), scale, 10.5);
  for (const s of RATING_STATS) assert.ok(Math.abs(r.stats[s].score - 70) <= 2, `${s} ${r.stats[s].score}`);
  assert.equal(r.type, 'complete');
});

test('fewer deaths is more survival, and the stat that stands out names the card', () => {
  const r = rate(player({ deaths: 200 }), scale, 10);
  assert.ok(r.stats.survival.score > 90, String(r.stats.survival.score));
  assert.equal(r.type, 'survival');
});

test('a handful of games stays near the middle', () => {
  // Five games at double the kills is luck; a hundred is not.
  const few = ratingValues(player({ games: 5, kills: 40, xKills: 20 })).kills;
  const many = ratingValues(player({ kills: 800 })).kills;
  assert.ok(few < 1.4 && many > 1.85, `${few} ${many}`);
});

test('the same form is worth more at a higher rank, and nobody passes 99', () => {
  assert.ok(rate(player(), scale, 18).overall > rate(player(), scale, 3).overall + 10);
  const best = rate(player({ kills: 4000, damage: 9_000_000, deaths: 1, stars: 100, won: 100, pool: 60 }), scale, 21);
  assert.equal(best.overall, 99);
  assert.ok(rate(player(), scale, null).overall < 70);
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
