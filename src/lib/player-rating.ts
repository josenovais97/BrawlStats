/**
 * The Player Card's numbers (Bubble 2.0, 2026-12-15): an overall rating and six
 * stats, each placed among every Ranked player with enough games. Pure: the
 * reads are in lib/player-rating-data.
 *
 * Each of kills, damage, survival and star player is measured against what an
 * average player does with the same brawlers, so a tank main is not marked down
 * for a sniper's damage. Few games pull a number towards average, or the card
 * would be all extremes on its first day.
 *
 * The rank comes first (owner, 2026-12-16: "we cannot have a gold player have a
 * better card than a master player"): every rank has its own range of overalls
 * and no range touches the next, so the stats only move a card inside its rank.
 * The stats follow the rank too, since the same kills are harder at Masters.
 */

import { RANK_ELO_FLOORS } from '@/lib/ranked-elo';

/** In the order the card shows them. */
export const RATING_STATS = ['wins', 'damage', 'kills', 'survival', 'star', 'pool'] as const;
export type RatingStat = (typeof RATING_STATS)[number];

/** Fewer games than this in the window and there is no card. */
export const MIN_RATING_GAMES = 8;
/** The players a card is placed among have at least this many. */
export const MIN_SCALE_GAMES = 20;
/** Days of games a card looks at. */
export const RATING_DAYS = 28;

/** A day a comparison may start from: inside the window, not in the future. */
export function sinceDayIn(since: string | null | undefined, windowFrom: string, today: string): string {
  return since && /^\d{4}-\d{2}-\d{2}$/.test(since) && since > windowFrom && since <= today ? since : windowFrom;
}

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

/**
 * 101 values per stat, the 0th to the 100th percentile. `final` is the same for
 * the scores on the cards, rank included: where a card's number stands ("Top
 * 12%"). A scale stored before 2026-12-16 has none.
 */
export type RatingScale = Record<RatingStat, number[]> & { players: number; final?: Record<RatingStat, number[]> };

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

const percentiles = (values: number[]) => {
  const sorted = [...values].sort((a, b) => a - b);
  return Array.from({ length: 101 }, (_, p) => Math.round(sorted[Math.min(sorted.length - 1, Math.round((p / 100) * (sorted.length - 1)))] * 10_000) / 10_000);
};

/** The scale from many players' sums, `elo` where their rank is known. */
export function ratingScale(all: (RatingSums & { elo?: number | null })[]): RatingScale {
  const out = { players: all.length } as RatingScale;
  const values = all.map(ratingValues);
  for (const stat of RATING_STATS) out[stat] = percentiles(values.map((v) => v[stat]));
  const ranked = all.flatMap((p, i) => (typeof p.elo === 'number' ? [{ elo: p.elo, v: values[i] }] : []));
  if (ranked.length > 0) {
    out.players = ranked.length;
    out.final = {} as Record<RatingStat, number[]>;
    for (const stat of RATING_STATS) out.final[stat] = percentiles(ranked.map((p) => statOf(placeOn(out[stat], p.v[stat]), p.elo)));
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

/** 40 for the last player, 70 for the middle one, 99 for the first: a stat among everyone, whatever their rank. */
export const scoreOf = (place: number) => Math.round(40 + 59 * Math.min(1, Math.max(0, place)));

/** The first overall of each rank, Bronze to Pro. A rank's cards end one below the next. */
const RANK_FROM = [40, 49, 57, 65, 72, 79, 87, 95];
/** How much of Pro counts as climbing it: the best players are about this far above its floor. */
const PRO_SPAN = 1250;
/** How far a stat can be from the middle of its rank. */
const STAT_REACH = 15;

export interface RatingBand {
  /** 0 Bronze to 7 Pro. */
  rank: number;
  /** The overalls a card of this rank can have. */
  from: number;
  to: number;
  /** 0 to 1 through the rank, its three divisions together. */
  progress: number;
}

/** The overalls open to a player with this elo. No rank is the start of Bronze. */
export function ratingBand(elo: number | null): RatingBand {
  const starts = RANK_ELO_FLOORS.filter((_, i) => i % 3 === 0).map(([, floor]) => floor);
  const mine = Math.max(0, elo ?? 0);
  const rank = Math.max(0, starts.findLastIndex((floor) => mine >= floor));
  const end = starts[rank + 1] ?? starts[rank] + PRO_SPAN;
  return { rank, from: RANK_FROM[rank], to: (RANK_FROM[rank + 1] ?? 100) - 1, progress: Math.min(1, (mine - starts[rank]) / (end - starts[rank])) };
}

/** A stat on the card, unrounded: the middle of the rank, moved by the place among everyone. */
function statOf(place: number, elo: number | null): number {
  const band = ratingBand(elo);
  const middle = band.from + (band.to - band.from) * band.progress;
  return middle + (place - 0.5) * 2 * (place > 0.5 ? Math.min(STAT_REACH, 99 - middle) : STAT_REACH);
}

/** What a player is, from the stat that stands out: none does for an even card. */
export type RatingType = RatingStat | 'complete';

export interface Rating {
  overall: number;
  type: RatingType;
  band: RatingBand;
  /** `place` is the share of players below this score. */
  stats: Record<RatingStat, { score: number; place: number }>;
}

/**
 * The card. The rank sets the range and the stats the place in it: half of that
 * is how far through the rank the player is, half the six stats (wins count
 * double). `elo` is null for an account without a rank.
 */
export function rate(sums: RatingSums, scale: RatingScale, elo: number | null): Rating {
  const values = ratingValues(sums);
  const band = ratingBand(elo);
  const raw = {} as Record<RatingStat, number>;
  const stats = {} as Rating['stats'];
  for (const stat of RATING_STATS) {
    raw[stat] = placeOn(scale[stat], values[stat]);
    const exact = statOf(raw[stat], elo);
    const place = scale.final ? placeOn(scale.final[stat], exact) : raw[stat];
    stats[stat] = { score: Math.round(exact), place: Math.round(place * 1000) / 1000 };
  }
  const weight = (stat: RatingStat) => (stat === 'wins' ? 2 : 1);
  const total = RATING_STATS.reduce((n, s) => n + weight(s), 0);
  const mean = RATING_STATS.reduce((n, s) => n + raw[s] * weight(s), 0) / total;
  // Nobody is first or last at all six: from the weakest tenth to the strongest one is the whole way.
  const form = Math.min(1, Math.max(0, (mean - 0.15) / 0.7));
  const overall = Math.min(band.to, Math.floor(band.from + (band.to + 1 - band.from) * (band.progress + form) * 0.5));

  // Anyone who plays a lot plays many brawlers, so that alone names a card only
  // when nothing else comes close (43 of 115 cards tried were named for it).
  // Measured among everyone, so a rank has every kind of player.
  const standing = (stat: RatingStat) => scoreOf(raw[stat]) - (stat === 'pool' ? 14 : 0);
  const [first] = [...RATING_STATS].sort((a, b) => standing(b) - standing(a));
  const others = RATING_STATS.filter((s) => s !== first && s !== 'pool');
  const around = others.reduce((n, s) => n + scoreOf(raw[s]), 0) / others.length;
  return { overall, stats, band, type: standing(first) - around >= 9 ? first : 'complete' };
}
