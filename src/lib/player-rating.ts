/**
 * The Player Card's numbers (Bubble 2.0, 2026-12-15): an overall rating and six
 * stats, each placed among every Ranked player with enough games. Pure: the
 * reads are in lib/player-rating-data.
 *
 * Each of kills, damage, survival and star player is measured against what an
 * average player does with the same brawlers, so a tank main is not marked down
 * for a sniper's damage. Few games pull a number towards average, or the card
 * would be all extremes on its first day.
 */

/** In the order the card shows them. */
export const RATING_STATS = ['wins', 'damage', 'kills', 'survival', 'star', 'pool'] as const;
export type RatingStat = (typeof RATING_STATS)[number];

/** Fewer games than this in the window and there is no card. */
export const MIN_RATING_GAMES = 8;
/** The players a card is placed among have at least this many. */
export const MIN_SCALE_GAMES = 20;
/** Days of games a card looks at. */
export const RATING_DAYS = 28;

/** One player's games in the window, as sums. `x*` is what an average player would have. */
export interface RatingSums {
  /** Games with numbers. */
  games: number;
  kills: number;
  xKills: number;
  deaths: number;
  xDeaths: number;
  damage: number;
  xDamage: number;
  stars: number;
  xStars: number;
  decided: number;
  won: number;
  /** How many brawlers the games are really spread over (2^entropy style; 1 = one main). */
  pool: number;
}

/** 101 values per stat, the 0th to the 100th percentile. */
export type RatingScale = Record<RatingStat, number[]> & { players: number };

/** How many average games each number is mixed with. */
const PRIOR = { kills: 10, damage: 10, survival: 10, star: 25, wins: 12 };

const index = (mine: number, expected: number, games: number, prior: number) => {
  const per = expected / Math.max(1, games);
  if (per <= 0) return 1;
  return (mine + prior * per) / (expected + prior * per);
};

/** The six numbers before they are placed. */
export function ratingValues(s: RatingSums): Record<RatingStat, number> {
  return {
    wins: (s.won + PRIOR.wins * 0.5) / (s.decided + PRIOR.wins),
    damage: index(s.damage, s.xDamage, s.games, PRIOR.damage),
    kills: index(s.kills, s.xKills, s.games, PRIOR.kills),
    // Upside down: fewer deaths than expected is above 1.
    survival: 1 / index(s.deaths, s.xDeaths, s.games, PRIOR.survival),
    star: index(s.stars, s.xStars, s.games, PRIOR.star),
    pool: s.pool,
  };
}

/** The number of brawlers games are spread over: 1 for a one-trick, n for n played equally. */
export function poolSize(games: number[]): number {
  const total = games.reduce((a, b) => a + b, 0);
  if (total <= 0) return 0;
  return Math.exp(-games.filter((g) => g > 0).reduce((h, g) => h + (g / total) * Math.log(g / total), 0));
}

/** The scale from many players' sums. */
export function ratingScale(all: RatingSums[]): RatingScale {
  const out = { players: all.length } as RatingScale;
  const values = all.map(ratingValues);
  for (const stat of RATING_STATS) {
    const sorted = values.map((v) => v[stat]).sort((a, b) => a - b);
    out[stat] = Array.from({ length: 101 }, (_, p) => {
      const v = sorted[Math.min(sorted.length - 1, Math.round((p / 100) * (sorted.length - 1)))];
      return Math.round(v * 10_000) / 10_000;
    });
  }
  return out;
}

/** The share of players below `value`, 0 to 1. */
export function placeOn(scale: number[], value: number): number {
  if (value <= scale[0]) return 0;
  if (value >= scale[100]) return 1;
  let lo = 0;
  let hi = 100;
  while (hi - lo > 1) {
    const mid = (lo + hi) >> 1;
    if (scale[mid] <= value) lo = mid;
    else hi = mid;
  }
  const span = scale[hi] - scale[lo];
  return (lo + (span > 0 ? (value - scale[lo]) / span : 0)) / 100;
}

/** 40 for the last player, 70 for the middle one, 99 for the first. */
export const scoreOf = (place: number) => Math.round(40 + 59 * Math.min(1, Math.max(0, place)));

/** What a player is, from the stat that stands out: none does for an even card. */
export type RatingType = RatingStat | 'complete';

export interface Rating {
  overall: number;
  type: RatingType;
  stats: Record<RatingStat, { score: number; place: number }>;
}

/**
 * The card. The overall is half the six stats (wins count double) and half the
 * rank, because being better than most at Masters and being better than most
 * at Bronze are not the same thing. `level` is the rank, 0 (Bronze I) to 21
 * (Pro) with the progress inside it, or null for an account without one.
 */
export function rate(sums: RatingSums, scale: RatingScale, level: number | null): Rating {
  const values = ratingValues(sums);
  const stats = {} as Rating['stats'];
  for (const stat of RATING_STATS) {
    const place = placeOn(scale[stat], values[stat]);
    stats[stat] = { score: scoreOf(place), place: Math.round(place * 1000) / 1000 };
  }
  const weight = (stat: RatingStat) => (stat === 'wins' ? 2 : 1);
  const total = RATING_STATS.reduce((n, s) => n + weight(s), 0);
  const form = RATING_STATS.reduce((n, s) => n + stats[s].score * weight(s), 0) / total;
  const rank = level === null ? null : 35 + 64 * Math.min(1, Math.max(0, level) / 21);
  const overall = Math.round(Math.min(99, rank === null ? form * 0.85 : form * 0.5 + rank * 0.5));

  // Anyone who plays a lot plays many brawlers, so that alone names a card only
  // when nothing else comes close (43 of 115 cards tried were named for it).
  const standing = (stat: RatingStat) => stats[stat].score - (stat === 'pool' ? 14 : 0);
  const [first] = [...RATING_STATS].sort((a, b) => standing(b) - standing(a));
  const others = RATING_STATS.filter((s) => s !== first && s !== 'pool');
  const around = others.reduce((n, s) => n + stats[s].score, 0) / others.length;
  return { overall, stats, type: standing(first) - around >= 9 ? first : 'complete' };
}
