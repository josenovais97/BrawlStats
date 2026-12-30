import 'server-only';

import { upgradeWorth, type Worth, type WorthKind } from '@/lib/upgrade-worth';
import { isListedMode } from '@/lib/battle-mode';
import { mergeBracketRows } from '@/lib/bracket-merge';
import { type BattleGame, battleFromStored } from '@/lib/bubble-battles';
import { combatFromStored, type CombatDay } from '@/lib/combat';
import { solveEloRate, type EloRate } from '@/lib/ranked-elo';
import { dayBefore, dayRange, type RankedGame } from '@/lib/ranked-season';
import { getBrawlerCatalog } from '@/lib/brawler-catalog';

import { unstable_cache } from 'next/cache';

import { cache } from 'react';

import { Prisma, type BrawlerStat as BrawlerStatModel } from '@/generated/prisma/client';
import { stripGameMarkup } from '@/lib/format';
import { getPrisma } from '@/lib/prisma';
import { isOptedOut } from '@/lib/opted-out';
import { brawlerPath, slugify } from '@/lib/slugs';
import type {
  AggregationRunSummary,
  BrawlerBuild,
  BrawlerPlacement,
  BrawlerStatRow,
  CatalogChangeEntry,
  MapConfidence,
  MetaMover,
  ModeBestPicks,
  RankedMapPick,
  RankedMapPicks,
  ModePick,
  Tier,
  TrophyGain,
  TrophyStanding,
} from '@/types/stats';

/**
 * Records a read failure that is being degraded to an empty result.
 *
 * Every database read in this file falls back rather than throwing, because
 * the site is built to work without a database — that behaviour is deliberate
 * and stays. What was wrong was doing it *silently*. On 2026-08-27 a Docker
 * build with no DATABASE_URL prerendered empty tier lists into the shipped
 * HTML, and because these catches said nothing the logs were clean, so the
 * cause took a long hunt to find. An empty page with a clean log is the worst
 * possible combination to debug.
 */
function swallow(where: string, error: unknown): void {
  console.error(`[stats] ${where} degraded to an empty result:`, error);
}


/**
 * Read side of the aggregation pipeline. Every function returns null (or an
 * empty result) when no database is configured, so the site stays functional
 * before Neon is provisioned.
 */

/**
 * Below this many *decided* battles the win rate is noise, so the tier list
 * shows the brawler as unrated rather than pretending to rank it.
 */
export const MIN_SAMPLE_FOR_TIER = 20;

/**
 * Battle types the win rate is computed from, shared by the write side
 * (`lib/aggregation.ts`) and every read that ranks brawlers.
 *
 * The API's `"ranked"` type is the trophy ladder, not the competitive mode, and
 * the distinction decides whether a ranking means anything. Measured over a
 * week of our own samples: trophy-ladder battles came back at a 78.0% win rate,
 * because a pool seeded from the global trophy leaderboard is mostly strong
 * players farming weaker lobbies. The same players in competitive Ranked won
 * 54.3%, where matchmaking pairs comparable opponents, so what is left is
 * closer to the brawler's own contribution.
 */
/**
 * How long a computed read is cached.
 *
 * Matched to the sampler: caching longer than the data changes means serving
 * numbers that are stale for no reason, and caching shorter means recomputing
 * an answer that cannot have moved. The sampler went from three hours to two
 * on 2026-08-27, so this followed it.
 */
const READ_CACHE_SECONDS = 7200;

export const COMPETITIVE_BATTLE_TYPES = ['soloRanked', 'teamRanked'] as const;

/**
 * Which half of the sample a tier list is built from.
 *
 * The two are genuinely different games and were never comparable, which is
 * why they get a page each rather than a toggle over one ranking:
 *
 * - `ranked` — competitive Ranked only (COMPETITIVE_BATTLE_TYPES). Matchmaking
 *   pairs comparable opponents, 3v3 modes only, no showdown. This is the list
 *   that answers "what is strong when both teams are trying".
 * - `trophy` — everything else, i.e. the trophy ladder. Far more data (roughly
 *   5x), the whole roster clears the sample floor, and showdown exists here.
 *   It answers "what is strong on ladder", where the answer is legitimately
 *   different.
 *
 * The format scopes *both* rates. Mixing them — a Ranked win rate against a
 * pick rate counted over every battle, which is what the single page used to
 * do — describes no population at all.
 */
export type TierFormat = 'ranked' | 'trophy';

export function isTierFormat(value: string | undefined): value is TierFormat {
  return value === 'ranked' || value === 'trophy';
}

/** Prisma `battleType` filter selecting one side of the split. */
function battleTypeFilter(format: TierFormat) {
  return format === 'ranked'
    ? { in: [...COMPETITIVE_BATTLE_TYPES] }
    : { notIn: [...COMPETITIVE_BATTLE_TYPES] };
}

/**
 * Floor for per-mode picks. Lower than MIN_SAMPLE_FOR_TIER because splitting by
 * mode divides the sample thirteen ways; shrinkage carries more of the load.
 */
const MIN_SAMPLE_FOR_MODE_PICK = 12;

/**
 * Strength of the prior pulling a brawler's win rate toward the cohort mean,
 * expressed in pseudo-battles.
 *
 * Without it the top of the tier list is whichever rarely-played brawler had a
 * lucky week: a 90% win rate over 50 battles outranked an 86% rate over 1,300.
 * At k=50 a brawler needs roughly 50 decided battles before its own record
 * outweighs the prior, which is about where the noise stops dominating.
 */
export const PRIOR_BATTLES = 50;

/** Keeps a re-centred rate inside 0-1 after the baseline has been shifted out. */
function clampRate(rate: number): number {
  return Math.min(Math.max(rate, 0), 1);
}

/**
 * Re-centres a brawler's win rate on the sampled population's mean, damped by
 * how much evidence there actually is.
 *
 * Two corrections happen here. First, empirical-Bayes shrinkage: a brawler
 * with few battles is pulled toward the cohort baseline, so thin samples
 * cannot reach the top of the list on noise alone. Second, the baseline is
 * subtracted and the result re-centred on 50%, turning the number into "better
 * or worse than average *within this sample*", which is the comparison a tier
 * list is actually making.
 *
 * Neither fixes bias in *which* brawlers get played, only in how often the
 * sampled players win. The cohort bias itself is handled upstream, by
 * computing win rates from competitive battles only — see
 * COMPETITIVE_BATTLE_TYPES in `lib/aggregation.ts`.
 */
export function normalizeWinRate(
  winRate: number | null,
  baselineWinRate: number | null,
  decidedSampleSize = 0,
): number | null {
  if (winRate === null) return null;
  if (baselineWinRate === null || baselineWinRate <= 0) return winRate;

  const shrunk =
    decidedSampleSize > 0
      ? (winRate * decidedSampleSize + baselineWinRate * PRIOR_BATTLES) /
        (decidedSampleSize + PRIOR_BATTLES)
      : baselineWinRate;

  return clampRate(shrunk - baselineWinRate + 0.5);
}

/**
 * Meta score: one 0-10 number combining how well a brawler performs with how
 * much it is actually played.
 *
 * Ranking on win rate alone has a specific failure mode. Shrinkage stops a
 * 20-battle fluke reaching the top, but it cannot distinguish a genuinely
 * strong staple from a niche pick that happens to win: a brawler played in
 * 0.13% of battles at 52% and one played in 3.4% at 52% get the same score,
 * even though only the second is actually shaping the meta.
 *
 * Pick rate is deliberately log-scaled. The roster spans two orders of
 * magnitude of usage (roughly 0.1% to 17%), so on a linear scale every brawler
 * outside the top handful would collapse into the same value.
 */

/**
 * Score anchors, per tier-list format.
 *
 * Within a format these stay absolute, for the original reason: a brawler's
 * score should mean the same thing across windows and modes rather than being
 * rescaled by whoever happens to be present. Across formats they cannot be
 * shared, because Ranked and the trophy ladder are different populations
 * measured against different denominators — the two pages never put their
 * numbers side by side, so one scale per page is the honest arrangement.
 *
 * Each pair sits just outside its format's own 5th-95th percentile, so roughly
 * a tenth of the roster clamps at the extremes by construction and the rest is
 * spread across the scale.
 *
 * **Absolute is not the same as permanent, and that distinction cost both
 * lists their calibration.** The previous values were measured before
 * 2026-08-30, when Ranked sampling went from ~1,538 battles a day to ~27,217
 * and the roster kept growing. Nothing re-derived them, and by 2026-09-24 the
 * two lists were wrong in opposite directions:
 *
 *   ranked  42% of the roster in D, 7% in S+A, nothing scoring above 8.2,
 *           and 17 brawlers clamped to zero on pick — indistinguishable.
 *   trophy  41% in S+A and 3 in D, with 15 brawlers clamped at the top of a
 *           pick ceiling of 1.5% that the roster had grown past (max 5.3%).
 *           Wendy, Cosmo and Amber were tied at a perfect 10.0.
 *
 * Re-measured the same day across both windows of each format, 168 and 214
 * observations:
 *
 *   ranked  pick 0.10%-3.70% (max 5.50)   adjusted win 43.3%-56.1%
 *   trophy  pick 0.30%-2.40% (max 5.30)   adjusted win 41.4%-57.0%
 *
 * The values below were chosen by scoring the live roster under each candidate
 * and reading the resulting distribution, not by taste.
 *
 * **Re-derived a second time the same day, against the corrected strength.**
 * The first pass was measured on the adjusted win rate; hours later that
 * stopped being what the score uses, because `blendStrength` began averaging
 * it with the skill-controlled estimate. Averaging with a shrunk estimate
 * narrows the spread — ranked went from 10.9 points between the 5th and 95th
 * percentiles to 9.0, trophy from 10.3 to 8.0 — while the anchors stayed 15.0
 * and 18.5 wide. The scale was then far wider than the data and scores bunched
 * toward the middle: the trophy list came out 46% C and 8% D.
 *
 * The lesson is narrower than "re-measure": an anchor is calibrated against
 * *the number it scales*, so changing what feeds it invalidates it even when
 * the population has not moved at all. Measured on the blended strength across
 * both windows of both formats: ranked p5 45.8 / p95 54.5, trophy 45.0 / 55.1.
 *
 * These give ranked S 10% / A 9% / B 16% / C 29% / D 34% and trophy
 * S 9% / A 8% / B 21% / C 28% / D 32%, each with about 5% clamped.
 *
 * `scripts/check-anchors.ts` re-measures this on every sampler run and says so
 * when the distribution drifts back outside them, because the failure mode
 * here is silence: a stale anchor produces a tier list that looks completely
 * normal and is quietly wrong.
 */
export const SCORE_ANCHORS = {
  ranked: { pickFloor: 0.0004, pickCeiling: 0.05, winFloor: 0.45, winCeiling: 0.56 },
  trophy: { pickFloor: 0.002, pickCeiling: 0.028, winFloor: 0.44, winCeiling: 0.56 },
} as const satisfies Record<TierFormat, {
  pickFloor: number;
  pickCeiling: number;
  winFloor: number;
  winCeiling: number;
}>;

/**
 * How the two halves are weighted, derived rather than chosen.
 *
 * The split used to be 0.65/0.35 by judgement. Measured on 2026-09-24 against
 * a within-player estimator — each player's win rate with a brawler minus
 * their own rate without it, which controls for player skill exactly and is
 * therefore the closest thing available to a bias-free strength signal:
 *
 *   adjusted win rate  vs that estimator   r = +0.77
 *   pick rate          vs that estimator   r = +0.22
 *   pick rate          vs adjusted win     r = +0.11
 *
 * So pick rate is a weak but real strength signal, not noise and not a
 * duplicate of the win rate — which is the case for keeping it. Its share of
 * the combined signal is 0.22/(0.77+0.22), about a fifth.
 *
 * At 0.35 it was carrying far more than that: because the log pick scale gets
 * used more fully than the win scale, a nominal 35% produced 45% of the actual
 * spread in scores, and brawlers moved forty places on popularity alone.
 * Pierce ranked 99th on win rate and 59th on score.
 *
 * 0.25 is the weight at which *effective* influence — pick rate's share of the
 * standard deviation of scores — comes out at 23%, which is where the
 * measurement says it belongs. Nominal weights and real influence are not the
 * same thing here, and it is the second that had to be matched.
 */
export const WIN_WEIGHT = 0.75;
export const PICK_WEIGHT = 0.25;

const clamp01 = (n: number) => Math.min(Math.max(n, 0), 1);

/**
 * How far the published win rate is moved toward the skill-controlled estimate.
 *
 * Half, because the two estimators are wrong about different things and
 * neither is the referee. The adjusted win rate corrects for the modes a
 * brawler is played in and carries the skill of whoever played it; the
 * within-player edge removes player skill exactly and compares a showdown
 * specialist's showdown games against their own Brawl Ball games. Averaging
 * two estimates whose biases point in opposite directions is worth more than
 * picking the one whose bias is easier to describe.
 *
 * They agree closely enough for the average to be stable — r = +0.77 measured
 * 2026-09-24 — and disagree where it matters: Bibi ranked 96th on the
 * published rate and 16th on the estimator, because she is played mostly by
 * weaker accounts and their results were being read as hers.
 *
 * A brawler with no edge — too few players carrying it, or days folded before
 * the competitive split existed — scores exactly as it did before, so the list
 * degrades to the old behaviour rather than to a hole.
 */
export const EDGE_SHARE = 0.5;

/**
 * Blends the two strength estimates, on the scale of the published rate.
 *
 * The edge arrives in win-rate points around zero and is re-centred on 50% to
 * sit on the same axis as the adjusted rate. Both are then bounded to a
 * plausible rate, because an average of two numbers cannot be allowed to leave
 * the range either of them could occupy.
 */
export function blendStrength(
  normalizedWinRate: number,
  skillEdge: number | null,
): number {
  if (skillEdge === null) return normalizedWinRate;
  const fromEdge = clampRate(0.5 + skillEdge / 100);
  return normalizedWinRate + EDGE_SHARE * (fromEdge - normalizedWinRate);
}

export function metaScore(
  normalizedWinRate: number | null,
  usageRate: number | null,
  format: TierFormat = 'ranked',
  skillEdge: number | null = null,
): number | null {
  if (normalizedWinRate === null) return null;

  const { pickFloor, pickCeiling, winFloor, winCeiling } = SCORE_ANCHORS[format];

  const strength = blendStrength(normalizedWinRate, skillEdge);
  const win = clamp01((strength - winFloor) / (winCeiling - winFloor));

  const pick =
    usageRate && usageRate > 0
      ? clamp01(
          (Math.log10(usageRate) - Math.log10(pickFloor)) /
            (Math.log10(pickCeiling) - Math.log10(pickFloor)),
        )
      : 0;

  return Math.round((win * WIN_WEIGHT + pick * PICK_WEIGHT) * 10 * 10) / 10;
}

/**
 * Cut-offs on the meta score, replacing the old win-rate-only thresholds.
 *
 * E and F were added on 2026-09-25 because D had become a dumping ground. It
 * spanned 0 to 4.0 -- the widest band on the scale -- and held 38 of the 106
 * rated brawlers, which is not a rating, it is a shrug. Splitting the bottom
 * three ways gives D 17, E 14 and F 7.
 *
 * F is safe to read as "do not pick", and that is checked arithmetic rather
 * than a label. Win rate carries WIN_WEIGHT (0.75) of the score, so even with
 * a pick-rate component of zero a brawler needs a normalized win rate under
 * ~48% to score below 2.0, and under ~49% to score below 3.0. Nothing lands
 * in E or F for being unpopular alone -- which matters, because the Daily's
 * "secret pick" finding exists to surface exactly those brawlers, and a tier
 * list that buried them would contradict the site's own front page. Nita, the
 * example on 2026-09-25 at 0.4% pick rate, sits in A.
 *
 * C is left alone at 36. It is the mode of the distribution -- the median
 * score is 4.7, in the middle of C's band -- and a large middle tier is an
 * honest description of a 106-brawler roster. Forcing every tier to the same
 * size would turn these into percentile ranks, which is the opposite of what
 * the anchored score is for: in a balanced meta, nobody should be S.
 */
export const SCORE_THRESHOLDS: { tier: Tier; minScore: number }[] = [
  { tier: 'S', minScore: 7.5 },
  { tier: 'A', minScore: 6.5 },
  { tier: 'B', minScore: 5.5 },
  { tier: 'C', minScore: 4.0 },
  { tier: 'D', minScore: 3.0 },
  { tier: 'E', minScore: 2.0 },
  { tier: 'F', minScore: 0 },
];

/** Expects a meta score from `metaScore`. */
export function assignTierFromScore(score: number | null): Tier | null {
  if (score === null) return null;
  return SCORE_THRESHOLDS.find((t) => score >= t.minScore)?.tier ?? 'F';
}

/**
 * Cut-offs on the normalized win rate. Brawl Stars is zero-sum, so once the
 * cohort bias is removed the mean sits at 50% and meaningful separation
 * happens in a narrow band around it.
 */
const TIER_THRESHOLDS: { tier: Tier; minWinRate: number }[] = [
  { tier: 'S', minWinRate: 0.55 },
  { tier: 'A', minWinRate: 0.52 },
  { tier: 'B', minWinRate: 0.485 },
  { tier: 'C', minWinRate: 0.45 },
  { tier: 'D', minWinRate: 0.43 },
  { tier: 'E', minWinRate: 0.41 },
  { tier: 'F', minWinRate: 0 },
];

/** Expects an already-normalized win rate — see `normalizeWinRate`. */
export function assignTier(normalizedWinRate: number | null): Tier | null {
  if (normalizedWinRate === null) return null;
  return TIER_THRESHOLDS.find((t) => normalizedWinRate >= t.minWinRate)?.tier ?? 'F';
}

// Re-exported so the many server callers keep importing tiers from one place,
// while `lib/tiers` stays importable from client components.
export { TIER_COLOR, TIER_ORDER } from '@/lib/tiers';

function toIsoDate(date: Date): string {
  return date.toISOString().slice(0, 10);
}

/**
 * The first day a `windowDays` window covers, as UTC midnight.
 *
 * The roll-ups key on a `DATE`, and comparing one against a timestamp is a
 * quiet bug: Postgres widens the date to midnight, so `day >= now() - 7 days`
 * drops the oldest day for any request made after 00:00 and the window
 * silently narrows as the day goes on. A page rendered at 23:00 would measure
 * less than one rendered at 01:00, from the same data.
 *
 * Flooring to a UTC day fixes both halves of that: the window is exactly
 * `windowDays` calendar days ending today, and it is the same window for every
 * request made on that day — which also means two callers asking for the same
 * window get byte-identical results, rather than results that drift apart by a
 * day's worth of battles.
 */
export function windowStartUtc(windowDays: number): Date {
  const now = new Date();
  return new Date(
    Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - (windowDays - 1)),
  );
}

/** Prisma row -> plain serialisable shape the pages render. */
function toStatRow(row: BrawlerStatModel): BrawlerStatRow {
  return {
    brawlerId: row.brawlerId,
    brawlerName: row.brawlerName,
    snapshotDate: toIsoDate(row.snapshotDate),
    winRate: row.winRate,
    baselineWinRate: row.baselineWinRate,
    usageRate: row.usageRate,
    avgTrophies: row.avgTrophies,
    avgRank: row.avgRank,
    sampleSize: row.sampleSize,
    decidedSampleSize: row.decidedSampleSize,
    ownerSampleSize: row.ownerSampleSize,
    windowDays: row.windowDays,
  };
}

/**
 * Rows from the most recent snapshot date present in the table. Returns an
 * empty array both when there is no database and when nothing has been
 * aggregated yet — callers distinguish via `hasDatabase()` if they care.
 */
async function compute_getLatestBrawlerStats(): Promise<BrawlerStatRow[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const latest = await prisma.brawlerStat.findFirst({
      orderBy: { snapshotDate: 'desc' },
      select: { snapshotDate: true },
    });
    if (!latest) return [];

    const rows = await prisma.brawlerStat.findMany({
      where: { snapshotDate: latest.snapshotDate },
      orderBy: [{ winRate: 'desc' }, { usageRate: 'desc' }],
    });

    return rows.map(toStatRow);
  } catch (error) {
    swallow('compute_getLatestBrawlerStats', error);
    // A missing table or an unreachable database must not break the page.
    return [];
  }
}

/** Latest aggregated row for a single brawler, or null if there is none. */
async function compute_getBrawlerStat(brawlerId: number): Promise<BrawlerStatRow | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const row = await prisma.brawlerStat.findFirst({
      where: { brawlerId },
      orderBy: { snapshotDate: 'desc' },
    });
    return row ? toStatRow(row) : null;
  } catch (error) {
    swallow('compute_getBrawlerStat', error);
    return null;
  }
}

/**
 * How far the cohort baseline may move between two snapshots before they stop
 * being comparable at all.
 *
 * The baseline is a one-number summary of *what was measured*: the mean win
 * rate across the whole sample. Real cohort drift between daily snapshots is
 * a fraction of a point. A large jump means the pipeline itself changed —
 * which is exactly what happened when win rates moved to competitive-only
 * battles and the baseline fell from 72.8% to 53.7% overnight. Re-centring
 * cancels the mean shift but not the change in what is being counted, so
 * every brawler appeared to move by up to 14 points. Snapshots either side of
 * such a jump are not comparable and are skipped.
 */
const MAX_BASELINE_SHIFT = 0.08;

/**
 * Which brawlers gained or lost ground since the last comparable snapshot.
 *
 * Movement is measured on the **meta score**, not on win rate alone. The tier
 * list ranks and assigns tiers on that score, so ranking movers on win rate
 * meant the two disagreed: a brawler whose win rate held while its pick rate
 * collapsed is falling down the tier list without ever showing up here. Both
 * inputs are still returned so a move can be explained rather than asserted.
 */
async function compute_getMetaMovers(lookbackDays = 7): Promise<MetaMover[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const latest = await prisma.brawlerStat.findFirst({
      orderBy: { snapshotDate: 'desc' },
      select: { snapshotDate: true, baselineWinRate: true },
    });
    if (!latest || latest.baselineWinRate === null) return [];

    const cutoff = new Date(latest.snapshotDate);
    cutoff.setUTCDate(cutoff.getUTCDate() - lookbackDays);

    // Every older snapshot with the baseline it was computed under, newest
    // first. One row per date is enough: the baseline is sample-wide, so it is
    // identical across a snapshot's rows.
    const candidates = await prisma.brawlerStat.groupBy({
      by: ['snapshotDate'],
      where: { snapshotDate: { lt: latest.snapshotDate } },
      _max: { baselineWinRate: true },
      orderBy: { snapshotDate: 'desc' },
    });

    const comparable = candidates.filter((c) => {
      const baseline = c._max.baselineWinRate;
      if (baseline === null) return false;
      return Math.abs(baseline - latest.baselineWinRate!) <= MAX_BASELINE_SHIFT;
    });
    if (comparable.length === 0) return [];

    // Prefer the newest comparable snapshot at or before the cutoff; if the
    // dataset is too young for that, fall back to the oldest comparable one,
    // which is the widest honest span available.
    const earlier =
      comparable.find((c) => c.snapshotDate <= cutoff) ??
      comparable[comparable.length - 1];

    const nowRows = await prisma.brawlerStat.findMany({
      where: { snapshotDate: latest.snapshotDate },
    });
    const thenRows = await prisma.brawlerStat.findMany({
      where: { snapshotDate: earlier.snapshotDate },
    });

    const before = new Map(thenRows.map((r) => [r.brawlerId, r]));
    const movers: MetaMover[] = [];

    for (const row of nowRows) {
      const prev = before.get(row.brawlerId);
      if (!prev) continue;

      const nowRate = normalizeWinRate(
        row.winRate,
        row.baselineWinRate,
        row.decidedSampleSize,
      );
      const prevRate = normalizeWinRate(
        prev.winRate,
        prev.baselineWinRate,
        prev.decidedSampleSize,
      );
      if (nowRate === null || prevRate === null) continue;

      // Both sides must clear the sample floor, or the "movement" is noise.
      if (
        row.decidedSampleSize < MIN_SAMPLE_FOR_TIER ||
        prev.decidedSampleSize < MIN_SAMPLE_FOR_TIER
      ) {
        continue;
      }

      const nowScore = metaScore(nowRate, row.usageRate);
      const prevScore = metaScore(prevRate, prev.usageRate);
      if (nowScore === null || prevScore === null) continue;

      movers.push({
        brawlerId: row.brawlerId,
        brawlerName: row.brawlerName,
        metaScoreNow: nowScore,
        metaScoreBefore: prevScore,
        metaScoreDelta: nowScore - prevScore,
        tierNow: assignTierFromScore(nowScore) ?? 'F',
        tierBefore: assignTierFromScore(prevScore) ?? 'F',
        winRateNow: nowRate,
        winRateBefore: prevRate,
        winRateDelta: nowRate - prevRate,
        usageNow: row.usageRate,
        usageBefore: prev.usageRate,
        usageDelta:
          row.usageRate !== null && prev.usageRate !== null
            ? row.usageRate - prev.usageRate
            : null,
        sampleSize: row.decidedSampleSize,
        fromDate: toIsoDate(earlier.snapshotDate),
        toDate: toIsoDate(latest.snapshotDate),
      });
    }

    return movers.sort(
      (a, b) => Math.abs(b.metaScoreDelta) - Math.abs(a.metaScoreDelta),
    );
  } catch (error) {
    swallow('compute_getMetaMovers', error);
    return [];
  }
}

/** Most recent detected catalogue changes, newest first. */
async function compute_getCatalogChanges(limit = 40): Promise<CatalogChangeEntry[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.catalogChange.findMany({
      orderBy: [{ detectedOn: 'desc' }, { id: 'desc' }],
      take: limit * 4,
    });

    // One line per change. Rows with no item (a brawler added or removed)
    // escaped the unique index, whose NULLs never collide, and Vince and
    // Cosmo were each written eight times on 2026-09-01 -- /news printed
    // them all (found 2026-10-30). The writer skips them now too.
    const seen = new Set<string>();
    const unique = rows.filter((row) => {
      const key = `${toIsoDate(row.detectedOn)}|${row.kind}|${row.brawlerId}|${row.itemId ?? ''}`;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    });

    return unique.slice(0, limit).map((row) => ({
      id: row.id,
      detectedOn: toIsoDate(row.detectedOn),
      kind: row.kind,
      brawlerId: row.brawlerId,
      brawlerName: row.brawlerName,
      itemId: row.itemId,
      itemName: row.itemName,
    }));
  } catch (error) {
    swallow('compute_getCatalogChanges', error);
    return [];
  }
}

/**
 * Every global brawler leaderboard this player appears on.
 *
 * The rankings endpoint tops out at 200 entries, so 200 is the deepest
 * placement that exists — there is no top-500 to show.
 */
export async function getPlayerBrawlerPlacements(
  playerTag: string,
): Promise<BrawlerPlacement[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.brawlerRankingEntry.findMany({
      where: { playerTag, region: 'global' },
      orderBy: { rank: 'asc' },
    });

    return rows.map((row) => ({
      brawlerId: row.brawlerId,
      brawlerName: row.brawlerName,
      rank: row.rank,
      trophies: row.trophies,
      region: row.region,
    }));
  } catch (error) {
    swallow('getPlayerBrawlerPlacements', error);
    return [];
  }
}

/** Ability-ownership rates for one brawler, newest snapshot. */
export async function getBrawlerBuild(brawlerId: number): Promise<BrawlerBuild | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const latest = await prisma.brawlerBuildStat.findFirst({
      where: { brawlerId },
      orderBy: { snapshotDate: 'desc' },
      select: { snapshotDate: true },
    });
    if (!latest) return null;

    const rows = await prisma.brawlerBuildStat.findMany({
      where: { brawlerId, snapshotDate: latest.snapshotDate },
      orderBy: { owners: 'desc' },
    });
    if (rows.length === 0) return null;

    /**
     * Share is normalised *within a kind*, not against every owner of the
     * brawler.
     *
     * The raw unlock rate is misleading here: most sampled players own a
     * brawler without having unlocked anything on it, so every option lands on
     * a similar small number (two star powers both showing ~16% of all
     * owners), which reads like a broken percentage rather than a comparison.
     * Dividing by the total unlocks of that kind makes the options sum to
     * 100% and answers the question actually being asked — of everyone who has
     * unlocked one of these, which do they have?
     *
     * A genuine 50/50 is a real answer: it means players unlock both.
     */
    const pick = (kind: string) => {
      const ofKind = rows.filter((r) => r.kind === kind);
      const totalPicks = ofKind.reduce((sum, r) => sum + r.owners, 0);

      return ofKind.map((r) => ({
        itemId: r.itemId,
        share: totalPicks > 0 ? r.owners / totalPicks : 0,
        unlockRate: r.totalOwners > 0 ? r.owners / r.totalOwners : 0,
        owners: r.owners,
      }));
    };

    return {
      brawlerId,
      sampleSize: rows[0].totalOwners,
      starPowers: pick('starPower'),
      gadgets: pick('gadget'),
      gears: pick('gear'),
    };
  } catch (error) {
    swallow('getBrawlerBuild', error);
    return null;
  }
}

/**
 * Where a trophy count sits against every player we have sampled.
 *
 * Returns null below a minimum population, because a percentile drawn from a
 * handful of rows says nothing.
 */
export async function getTrophyPercentile(trophies: number): Promise<TrophyStanding | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const total = await prisma.sampledPlayer.count({ where: { trophies: { not: null } } });
    if (total < 100) return null;

    const below = await prisma.sampledPlayer.count({
      where: { trophies: { not: null, lt: trophies } },
    });

    return { percentile: below / total, population: total };
  } catch (error) {
    swallow('getTrophyPercentile', error);
    return null;
  }
}

/** One rung of the Ranked ladder, and how many sampled players sit on it. */
export interface RankedRung {
  /** The game's own name, e.g. "MYTHIC I". */
  rank: string;
  players: number;
  /** Share of ranked players on this rung, 0-1. */
  share: number;
  /** Share of ranked players on this rung or above, 0-1. */
  atOrAbove: number;
  minElo: number;
  maxElo: number;
}

/**
 * The whole Ranked ladder and how crowded each rung is.
 *
 * The game publishes no Ranked leaderboard and no rank distribution — there is
 * no endpoint for either — so "what fraction of players actually reach Mythic"
 * is a question with no published answer anywhere. It has one here only
 * because the sampler records each player's rank as it goes.
 *
 * Ordered by Elo rather than by name, because the names are the game's and
 * their order is not alphabetical.
 *
 * Two exclusions, and the second one is the whole difference between a chart
 * and a wrong chart. Players with no rank name have not played Ranked at all.
 * Players sitting on exactly `RANKED_RESET_ELO` have been reset by the season
 * rollover and not played since — the Ranked board already excludes them for
 * the same reason, and measured on 2026-09-24 they were 1,897 of the 2,180
 * accounts showing Silver I. Counting them put a quarter of the whole ladder
 * on one rung and understated every rung above it.
 *
 * The cost is that someone who reset, played, and happens to sit on exactly
 * 750 again is dropped. That is the trade the board already makes, and one
 * missing account is better than two thousand phantom ones.
 */
async function compute_getRankedLadder(): Promise<RankedRung[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.$queryRaw<
      { rank: string; players: bigint; min_elo: number; max_elo: number }[]
    >`
      SELECT ranked_rank_name AS rank,
        COUNT(*) AS players,
        MIN(ranked_elo) AS min_elo,
        MAX(ranked_elo) AS max_elo
      FROM sampled_players
      WHERE ranked_elo IS NOT NULL
        AND ranked_elo <> ${RANKED_RESET_ELO}
        AND ranked_rank_name IS NOT NULL
        AND ranked_rank_name <> ''
      GROUP BY ranked_rank_name
      ORDER BY MIN(ranked_elo)
    `;

    const total = rows.reduce((sum, r) => sum + Number(r.players), 0);
    if (total < MIN_RANKED_POPULATION) return [];

    // Walked from the top so each rung carries "this rung or better", which is
    // the number a reader is actually looking for.
    let running = 0;
    const out: RankedRung[] = [];
    for (let i = rows.length - 1; i >= 0; i -= 1) {
      const row = rows[i];
      const players = Number(row.players);
      running += players;
      out.unshift({
        rank: row.rank,
        players,
        share: players / total,
        atOrAbove: running / total,
        minElo: row.min_elo,
        maxElo: row.max_elo,
      });
    }
    return out;
  } catch (error) {
    swallow('compute_getRankedLadder', error);
    return [];
  }
}

/** Below this a distribution is describing the sample, not the game. */
const MIN_RANKED_POPULATION = 500;

export const getRankedLadder = cachedRead('ranked-ladder', compute_getRankedLadder);

/** Where one Elo sits against every ranked player we have sampled. */
export interface RankedEloStanding {
  /** Share of ranked players strictly below this Elo, 0-1. */
  percentile: number;
  population: number;
}

/**
 * The Ranked counterpart to `getTrophyPercentile`.
 *
 * Deliberately not cached per Elo: the argument is a player's own number, so a
 * cache keyed on it would hold an entry per distinct Elo — thousands of them,
 * each answering one account. Two counts against an indexed column is cheaper
 * than that, and `/player` is already the route that does per-account work.
 */
export async function getRankedPercentile(elo: number): Promise<RankedEloStanding | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    // The same population the ladder draws, or a player would be placed
    // against a denominator the chart beside it does not show.
    const played = { not: RANKED_RESET_ELO } as const;
    const total = await prisma.sampledPlayer.count({
      where: { rankedElo: { ...played }, rankedRankName: { not: null } },
    });
    if (total < MIN_RANKED_POPULATION) return null;

    const below = await prisma.sampledPlayer.count({
      where: { rankedElo: { ...played, lt: elo }, rankedRankName: { not: null } },
    });

    return { percentile: below / total, population: total };
  } catch (error) {
    swallow('getRankedPercentile', error);
    return null;
  }
}

/**
 * How many distinct buffies have actually been observed across the sampled
 * population, per kind.
 *
 * The API publishes no buffie catalogue, and assuming three per brawler
 * overstates the total — not every brawler has one released. Counting the
 * distinct (brawler, kind) pairs anyone in a large maxed-out sample owns is a
 * far closer denominator, and it self-corrects as more ship.
 */
async function compute_getReleasedBuffieCount(): Promise<number | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const rows = await prisma.$queryRaw<{ total: bigint }[]>`
      SELECT
        COUNT(DISTINCT CASE WHEN buffie_gadget      THEN brawler_id END) +
        COUNT(DISTINCT CASE WHEN buffie_star_power  THEN brawler_id END) +
        COUNT(DISTINCT CASE WHEN buffie_hyper_charge THEN brawler_id END) AS total
      FROM player_brawler_snapshots
    `;
    const total = Number(rows[0]?.total ?? 0);
    return total > 0 ? total : null;
  } catch (error) {
    swallow('compute_getReleasedBuffieCount', error);
    return null;
  }
}

export interface CoverageStats {
  brawlers: number;
  players: number;
  battles: number;
  /** Competitive Ranked battles only — see `compute_getCoverageStats`. */
  rankedBattles: number;
}

/**
 * Headline counts for the landing page.
 *
 * Real numbers rather than invented ones — if the database is empty the
 * homepage falls back to the brawler count alone rather than showing zeroes.
 */
async function compute_getCoverageStats(): Promise<CoverageStats | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    // Sequential so the page never needs more than one connection.
    const players = await prisma.sampledPlayer.count();
    // Summed from the roll-up, which is now the only table that spans the
    // whole retained window — counting `battle_samples` would report the last
    // few days and read as a collapse in coverage.
    const battleAgg = await prisma.battleDailyStat.aggregate({ _sum: { battles: true } });
    const battles = battleAgg._sum.battles ?? 0;
    /*
     * Competitive battles from the roll-up, not `brawlerRankingEntry.count()`.
     *
     * That count was the brawler *leaderboard* table, which the game API caps
     * at 200 entries per brawler. With 106 brawlers it is pinned at 21,200 and
     * is replaced wholesale on every run, so it sat unchanged at "21.2K" for
     * days next to three counters that were climbing — which reads as the
     * sampler having stopped. It was never a measure of sampling at all.
     *
     * This counts what the label claims: Ranked battles actually observed.
     */
    const rankedAgg = await prisma.battleDailyStat.aggregate({
      _sum: { battles: true },
      where: { battleType: { in: [...COMPETITIVE_BATTLE_TYPES] } },
    });
    const rankedBattles = rankedAgg._sum.battles ?? 0;
    const brawlers = await prisma.brawlerCatalogEntry.findMany({
      distinct: ['brawlerId'],
      select: { brawlerId: true },
    });

    return {
      brawlers: brawlers.length,
      players,
      battles,
      rankedBattles,
    };
  } catch (error) {
    swallow('compute_getCoverageStats', error);
    return null;
  }
}

/** Most recent cron run, used to show data freshness on the tier list. */
/*
 * Deliberately NOT cached, unlike every other read in this file.
 *
 * This is the site's freshness claim — "Sampled 2 hours ago" under the
 * numbers — and a cached freshness claim is a contradiction. Wrapping it at
 * the same one-hour TTL as everything else made the homepage report a run that
 * had already been superseded, so a sampling run could finish and the page
 * would still insist the data was two hours old.
 *
 * It costs nothing to leave uncached: one row, ordered by a column with an
 * index on it. The bytes saved by caching it would not register against the
 * transfer budget; the credibility lost does.
 */
export async function getLastAggregationRun(): Promise<AggregationRunSummary | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const run = await prisma.aggregationRun.findFirst({
      orderBy: { startedAt: 'desc' },
    });
    if (!run) return null;

    return {
      startedAt: run.startedAt.toISOString(),
      finishedAt: run.finishedAt?.toISOString() ?? null,
      playersSampled: run.playersSampled,
      battlesRecorded: run.battlesRecorded,
      brawlersUpdated: run.brawlersUpdated,
      status: run.status,
      notes: run.notes,
    };
  } catch (error) {
    swallow('getLastAggregationRun', error);
    return null;
  }
}

/**
 * Records a looked-up tag in the sampling pool. Fire-and-forget: a failure
 * here should never affect the page the visitor asked for.
 */
/**
 * How strong a brawler has to be before it counts toward meta coverage.
 *
 * Owning an S-tier brawler at power 1 does not mean you can play it, so
 * coverage asks what a player could actually field rather than what they have
 * unlocked. Nine rather than eleven because eleven is the ceiling and is
 * already counted separately as `powerElevenCount` -- two different questions,
 * and collapsing them into one number would answer neither.
 */
export const USABLE_POWER = 9;

/**
 * How many never-seen profiles a page view may add to the sample pool per
 * hour (2026-10-23).
 *
 * People look up a few new accounts an hour. A crawler walking /player from
 * thousands of addresses added 11,832 in a morning; the sampler reads new
 * members first, so every run overran, the precompute behind it never ran,
 * and the site went down computing everything live. Past the allowance the
 * page still renders; the account just is not queued for sampling or history.
 */
const NEW_LOOKUPS_PER_HOUR = 60;
let lookupHour = -1;
let lookupsThisHour = 0;

function admitNewLookup(): boolean {
  const hour = Math.floor(Date.now() / 3_600_000);
  if (hour !== lookupHour) {
    lookupHour = hour;
    lookupsThisHour = 0;
  }
  lookupsThisHour += 1;
  return lookupsThisHour <= NEW_LOOKUPS_PER_HOUR;
}

export async function recordLookup(reading: {
  tag: string;
  name?: string;
  trophies: number;
  highestTrophies: number;
  brawlerCount: number;
  iconId?: number;
  rankedElo?: number;
  rankedRankName?: string;
  highestRankedElo?: number;
  highestRankedRankName?: string;
  /** Every brawler the player owns, with its power level. */
  roster?: { id: number; power: number }[];
}) {
  const prisma = getPrisma();
  if (!prisma) return;

  const {
    tag,
    name,
    trophies,
    highestTrophies,
    brawlerCount,
    iconId,
    rankedElo,
    rankedRankName,
    highestRankedElo,
    highestRankedRankName,
    roster,
  } = reading;

  const standing = {
    iconId,
    rankedElo,
    rankedRankName,
    highestRankedElo,
    highestRankedRankName,
  };

  try {
    // A profile nobody sampled before joins the pool only within the hourly
    // allowance; see admitNewLookup.
    if (isOptedOut(tag)) return;
    // Every lookup, inside the allowance or not, makes the name searchable
    // (2026-10-28, lib/player-search): one small row, no API calls.
    if (name) {
      await prisma.playerName.upsert({
        where: { tag },
        create: { tag, name, trophies: trophies ?? null, iconId: iconId ?? null },
        update: { name, trophies: trophies ?? null, iconId: iconId ?? null, seenAt: new Date() },
      });
    }
    const known = await prisma.sampledPlayer.findUnique({ where: { tag }, select: { tag: true } });
    if (!known && !admitNewLookup()) return;

    await prisma.sampledPlayer.upsert({
      where: { tag },
      create: { tag, name, trophies, source: 'lookup', ...standing },
      update: { name, trophies, ...standing },
    });
    // An elo written between two sampler readings breaks the pairing of elo
    // change and Ranked games (lib/aggregation recordEloStep): restart it.
    if (typeof rankedElo === 'number') {
      await prisma.$executeRaw`UPDATE sampled_players SET ranked_elo_at = NULL, ranked_wins = 0, ranked_losses = 0 WHERE tag = ${tag}`;
    }

    // The row above is overwritten on every visit, so it can only say "how
    // many now". This one keeps the history: one point per day, last reading
    // of the day wins, so a refreshed page cannot write unbounded rows.
    /*
     * The three evolution readings, computed here rather than at the call site
     * so every caller records the same thing. A second page that recorded
     * coverage its own way would produce a timeline that steps at the moment
     * somebody opened a different tab, which is the kind of bug that is
     * invisible until a chart looks wrong months later.
     *
     * Coverage is the share of the CURRENT top of the tier list a player can
     * field, so it moves when the meta moves and not only when the player does
     * -- which is the honest reading. Someone who unlocks nothing and watches
     * their coverage fall because the meta shifted has genuinely got worse at
     * fielding it.
     *
     * Failure here must not cost the trophy point: `swallow` already wraps the
     * whole function, but an exception before the upsert would lose a reading
     * that is otherwise fine, so the meta read has its own catch.
     */
    let powerElevenCount: number | undefined;
    let metaCoverage: number | undefined;
    if (roster && roster.length > 0) {
      powerElevenCount = roster.filter((b) => b.power >= 11).length;
      try {
        const meta = await getMetaIndex('ranked', 7);
        const top = [...meta.values()].filter((b) => b.tier === 'S' || b.tier === 'A');
        if (top.length > 0) {
          const usable = new Set(
            roster.filter((b) => b.power >= USABLE_POWER).map((b) => b.id),
          );
          metaCoverage =
            top.filter((b) => usable.has(b.brawlerId)).length / top.length;
        }
      } catch (error) {
        swallow('recordLookup.metaCoverage', error);
      }
    }

    const point = {
      trophies,
      highestTrophies,
      brawlerCount,
      rankedElo: rankedElo ?? null,
      powerElevenCount: powerElevenCount ?? null,
      metaCoverage: metaCoverage ?? null,
    };

    await prisma.playerTrophyPoint.upsert({
      where: { playerTag_recordedOn: { playerTag: tag, recordedOn: todayUtcDate() } },
      create: { playerTag: tag, recordedOn: todayUtcDate(), ...point },
      update: point,
    });
  } catch (error) {
    swallow('recordLookup', error);
    // Intentionally silent.
  }
}

/**
 * A player whose Player Card was opened in the app joins the sampling pool
 * like a looked-up profile, within the same hourly allowance, so their card
 * fills four weeks instead of staying at the log's last 25 battles (owner,
 * 2026-12-30). Only new players: a known one is left alone, since an elo
 * written between two sampler readings restarts its pairing (recordLookup).
 */
export async function followPlayer(reading: {
  tag: string;
  name?: string;
  trophies: number;
  iconId?: number;
  rankedElo?: number;
  rankedRankName?: string;
  highestRankedElo?: number;
  highestRankedRankName?: string;
}): Promise<void> {
  const prisma = getPrisma();
  if (!prisma || !reading.tag || isOptedOut(reading.tag)) return;
  try {
    const known = await prisma.sampledPlayer.findUnique({ where: { tag: reading.tag }, select: { tag: true } });
    if (known || !admitNewLookup()) return;
    const { tag, name, trophies, ...standing } = reading;
    await prisma.sampledPlayer.upsert({
      where: { tag },
      create: { tag, name, trophies, source: 'lookup', ...standing },
      update: {},
    });
  } catch (error) {
    swallow('followPlayer', error);
  }
}

/** Midnight UTC today, matching the `@db.Date` columns. */
function todayUtcDate(): Date {
  return new Date(`${toIsoDate(new Date())}T00:00:00.000Z`);
}

export interface TrophyPoint {
  date: string;
  trophies: number;
  highestTrophies: number;
  brawlerCount: number;
  /** Ranked Elo that day; null on days recorded before it was, or unranked. */
  rankedElo?: number | null;
}

/**
 * A player's recorded trophy history, oldest first.
 *
 * Returns fewer than two points far more often than not — the history only
 * starts the first time a profile is viewed, so a first-time visitor has
 * exactly one. Callers are expected to render nothing rather than a chart of
 * one dot.
 */
export async function getTrophyHistory(
  tag: string,
  days = 90,
): Promise<TrophyPoint[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = new Date(Date.now() - days * 86_400_000);
    const rows = await prisma.playerTrophyPoint.findMany({
      where: { playerTag: tag, recordedOn: { gte: since } },
      orderBy: { recordedOn: 'asc' },
    });

    return rows.map((row) => ({
      date: toIsoDate(row.recordedOn),
      trophies: row.trophies,
      highestTrophies: row.highestTrophies,
      brawlerCount: row.brawlerCount,
      rankedElo: row.rankedElo,
    }));
  } catch (error) {
    swallow('getTrophyHistory', error);
    return [];
  }
}

/**
 * How stale a player's newest snapshot may be and still count as "climbing".
 */
const GAIN_FRESHNESS_DAYS = 3;

/** Widest gap between two snapshots that still yields a meaningful rate. */
const GAIN_MAX_SPAN_DAYS = 7;

/**
 * Biggest trophy climbers, from each player's own two most recent snapshots.
 *
 * `player_brawler_snapshots` stores per-brawler trophies per player per day, so
 * summing a player's rows for a date reconstructs their total on that date.
 *
 * Note this deliberately does *not* compare the two most recent snapshot
 * *dates*. Sampling walks the pool least-recently-sampled first, so any two
 * consecutive days are mostly disjoint sets of players by design: measured on
 * real data, two adjacent snapshot dates covering 535 and 224 players shared
 * exactly one. Pairing each player against their own previous snapshot instead
 * means everyone sampled twice contributes.
 *
 * Because those spans differ per player, ranking is by trophies per day. A
 * five-day gap would otherwise always outrank a one-day gap.
 */
async function compute_getTrophyGains(limit = 10): Promise<TrophyGain[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.playerBrawlerSnapshot.groupBy({
      by: ['playerTag', 'snapshotDate'],
      _sum: { trophies: true },
    });
    if (rows.length === 0) return [];

    // Newest snapshot date in the table anchors freshness, so a stale database
    // does not silently publish month-old movement as today's.
    let newestOverall = 0;
    const byPlayer = new Map<string, { date: number; total: number }[]>();
    for (const row of rows) {
      const date = row.snapshotDate.getTime();
      if (date > newestOverall) newestOverall = date;
      const list = byPlayer.get(row.playerTag) ?? [];
      list.push({ date, total: row._sum.trophies ?? 0 });
      byPlayer.set(row.playerTag, list);
    }

    const cutoff = newestOverall - GAIN_FRESHNESS_DAYS * 86_400_000;
    const gains: (TrophyGain & { perDay: number })[] = [];

    for (const [tag, snapshots] of byPlayer) {
      if (snapshots.length < 2) continue;
      snapshots.sort((a, b) => b.date - a.date);
      const [latest, previous] = snapshots;

      if (latest.date < cutoff) continue;

      const days = Math.round((latest.date - previous.date) / 86_400_000);
      if (days < 1 || days > GAIN_MAX_SPAN_DAYS) continue;

      const gain = latest.total - previous.total;
      if (gain <= 0) continue;

      gains.push({
        tag,
        name: null,
        trophies: latest.total,
        gain,
        perDay: gain / days,
        days,
        from: toIsoDate(new Date(previous.date)),
        to: toIsoDate(new Date(latest.date)),
      });
    }

    const top = gains.sort((a, b) => b.perDay - a.perDay).slice(0, limit);
    if (top.length === 0) return [];

    // One lookup for the names rather than one per row.
    const named = await prisma.sampledPlayer.findMany({
      where: { tag: { in: top.map((g) => g.tag) } },
      select: { tag: true, name: true },
    });
    // Rows sampled before names were sanitised still carry the game's colour
    // markup, so it is stripped on the way out too.
    const names = new Map(named.map((n) => [n.tag, n.name && stripGameMarkup(n.name)]));

    return top.map((gain) => ({
      tag: gain.tag,
      name: names.get(gain.tag) ?? null,
      trophies: gain.trophies,
      gain: gain.gain,
      days: gain.days,
      from: gain.from,
      to: gain.to,
    }));
  } catch (error) {
    swallow('compute_getTrophyGains', error);
    return [];
  }
}

/**
 * Below this many competitive battles in a mode, fall back to every battle.
 */
const MIN_COMPETITIVE_FOR_MODE = 40;

/**
 * Placement at or above which a showdown finish counts as a win.
 *
 * Showdown reports `result: "rank"` and a placement instead of victory/defeat,
 * so without this every showdown brawler has zero decided battles and the mode
 * can never show picks. The cut-offs match where the game itself starts
 * awarding trophies: top 4 of 10 in solo, top 2 of 5 teams in duo.
 */
const SHOWDOWN_WIN_RANK: Record<string, number> = {
  soloShowdown: 4,
  duoShowdown: 2,
};

/**
 * Best brawlers per game mode, computed in one pass.
 *
 * The events page renders several slots at once, so this deliberately groups
 * every mode in a single pair of queries rather than issuing one per event.
 *
 * Win rate prefers competitive battles, for the same reason the tier list does:
 * ladder battles measure who was playing, not what they played. But competitive
 * Ranked is 3v3 only, so showdown modes have no ranked data at all and would
 * otherwise never show picks. Those fall back to every battle, where the
 * per-mode baseline still does most of the corrective work.
 *
 * Each mode is scored against its own baseline, because modes are not equally
 * winnable: a 30% win rate is strong in solo showdown and dreadful in gem grab,
 * and one global threshold would rank every showdown brawler last.
 */
async function computeBestPicksByMode(
  perMode = 3,
  windowDays = 7,
): Promise<Map<string, ModeBestPicks>> {
  const prisma = getPrisma();
  const out = new Map<string, ModeBestPicks>();
  if (!prisma) return out;

  try {
    const since = windowStartUtc(windowDays);
    const where = { day: { gte: since } };

    // `rank` is in the grouping so showdown placements can be folded into
    // wins and losses; it is null for every mode that reports a result.
    const [lineupGroups, allGroups] = await Promise.all([
      // The competitive half from whole lineups (see `ranked_lineup_daily`).
      prisma.rankedLineupDaily.groupBy({
        by: ['mode', 'brawlerId'],
        where,
        _sum: { wins: true, losses: true },
      }),
      prisma.battleDailyStat.groupBy({
        by: ['mode', 'brawlerId', 'brawlerName', 'result', 'rank'],
        where,
        _sum: { battles: true },
      }),
    ]);
    const nameOf = new Map(allGroups.map((g) => [g.brawlerId, g.brawlerName]));

    type Acc = { name: string; wins: number; losses: number; total: number };
    type Groups = typeof allGroups;

    function fold(groups: Groups): Map<string, Map<number, Acc>> {
      const byMode = new Map<string, Map<number, Acc>>();
      for (const g of groups) {
        const mode = byMode.get(g.mode) ?? new Map<number, Acc>();
        const acc = mode.get(g.brawlerId) ?? {
          name: g.brawlerName,
          wins: 0,
          losses: 0,
          total: 0,
        };
        const n = g._sum.battles ?? 0;
        const winRank = SHOWDOWN_WIN_RANK[g.mode];

        if (g.result === 'victory') acc.wins += n;
        else if (g.result === 'defeat') acc.losses += n;
        else if (g.result === 'rank' && winRank !== undefined && g.rank !== null) {
          if (g.rank <= winRank) acc.wins += n;
          else acc.losses += n;
        }

        acc.total += n;
        mode.set(g.brawlerId, acc);
        byMode.set(g.mode, mode);
      }
      return byMode;
    }

    const rankedByMode = new Map<string, Map<number, Acc>>();
    for (const g of lineupGroups) {
      const wins = g._sum.wins ?? 0;
      const losses = g._sum.losses ?? 0;
      const mode = rankedByMode.get(g.mode) ?? new Map<number, Acc>();
      mode.set(g.brawlerId, {
        name: nameOf.get(g.brawlerId) ?? `Brawler ${g.brawlerId}`,
        wins,
        losses,
        total: wins + losses,
      });
      rankedByMode.set(g.mode, mode);
    }
    const allByMode = fold(allGroups);

    for (const [mode, everything] of allByMode) {
      const competitive = rankedByMode.get(mode);
      const competitiveDecided = competitive
        ? [...competitive.values()].reduce((s, a) => s + a.wins + a.losses, 0)
        : 0;

      const brawlers =
        competitiveDecided >= MIN_COMPETITIVE_FOR_MODE ? competitive! : everything;

      let popWins = 0;
      let popDecided = 0;
      let popTotal = 0;
      for (const acc of brawlers.values()) {
        popWins += acc.wins;
        popDecided += acc.wins + acc.losses;
        popTotal += acc.total;
      }
      if (popDecided === 0) continue;
      const baseline = popWins / popDecided;

      const picks: ModePick[] = [...brawlers]
        .map(([brawlerId, acc]) => {
          const decided = acc.wins + acc.losses;
          const raw = decided > 0 ? acc.wins / decided : 0;
          return {
            brawlerId,
            brawlerName: acc.name,
            winRate: raw,
            pickRate: popTotal > 0 ? acc.total / popTotal : 0,
            decidedSampleSize: decided,
            score: normalizeWinRate(raw, baseline, decided) ?? 0.5,
          };
        })
        .filter((p) => p.decidedSampleSize >= MIN_SAMPLE_FOR_MODE_PICK)
        .sort((a, b) => b.score - a.score)
        .slice(0, perMode);

      if (picks.length === 0) continue;
      out.set(mode, { mode, picks, sampleSize: popDecided, baselineWinRate: baseline });
    }

    return out;
  } catch (error) {
    swallow('computeBestPicksByMode', error);
    return out;
  }
}

/**
 * Windows the tier list can be viewed over.
 *
 * 30d is gone. It was the widest window and the least asked for, and every
 * window costs a distinct URL now that the choice lives in the path rather
 * than a query string — three windows across two formats and a dozen modes is
 * a lot of pages for a view nobody opened.
 *
 * 24h stays, but as a variant rather than the default, because the sample does
 * not support it as one. Measured 2026-08-25: over 24h, 28 of 106 brawlers
 * clear MIN_SAMPLE_FOR_TIER in Ranked against 105 over 7d, and per mode it is
 * a single brawler against 65-76. A default that ranks a quarter of the roster
 * and empties every mode page is a worse answer than a slightly older one.
 *
 * Note that a `days` of 1 means "since UTC midnight", not a trailing 24 hours
 * — see `windowStartUtc`. So the 24h view holds anywhere from minutes to a
 * full day of battles depending on when it is opened, which is the other
 * reason it is not the default.
 */
export const TIER_WINDOWS = {
  '24h': { days: 1, label: 'Meta', sublabel: '24h' },
  '7d': { days: 7, label: 'Recent', sublabel: '7d' },
} as const;

export type TierWindowKey = keyof typeof TIER_WINDOWS;

/**
 * The window a bare tier-list URL means.
 *
 * Load-bearing for the URL scheme: this is the one window that does *not* get
 * a path segment, so that `/tier-list/ranked` and `/tier-list/ranked/7d` never
 * both exist as pages ranking against each other.
 */
export const DEFAULT_TIER_WINDOW: TierWindowKey = '7d';

export function isTierWindow(value: string | undefined): value is TierWindowKey {
  return value !== undefined && value in TIER_WINDOWS;
}

/**
 * Recomputes brawler win and pick rates over an arbitrary window, straight from
 * `battle_daily_stats`, for one tier-list format.
 *
 * The cron writes one precomputed row per brawler per day at a fixed 7-day
 * window, which is what the homepage and brawler pages read. The tier list
 * needs three windows side by side for each of two formats, and storing six
 * rows per brawler per day would mean widening the table's unique key.
 * Recomputing instead is a single grouped query over a table in the tens of
 * thousands of rows, and the page that calls it revalidates hourly, so it runs
 * about once an hour.
 *
 * Unlike `recomputeBrawlerStats`, both rates are scoped to the same battles —
 * see TierFormat for why the old mixed pairing was not measuring anything.
 */
async function computeBrawlerStatsForWindow(
  windowDays: number,
  mode?: string,
  format: TierFormat = 'ranked',
  bracket?: number,
): Promise<BrawlerStatRow[]> {
  /*
   * The Ranked list from whole lineups since 2026-10-13: all six brawlers of
   * every sampled Ranked battle (`ranked_lineup_daily`), about six times the
   * evidence of the sampled players' own picks. The tier list's windows (24h
   * and 7d) are well inside what that roll-up holds; anything longer, and the
   * trophy ladder, which has no lineup roll-up, read the sampled picks.
   */
  if (format === 'ranked' && windowDays <= LINEUP_WINDOW_DAYS) {
    const rows = await computeLineupStats(windowDays, mode, bracket);
    if (rows.length > 0) return rows;
  }
  return computeBrawlerStatsIn(
    { gte: windowStartUtc(windowDays) },
    windowDays,
    mode,
    format,
    bracket,
  );
}

/**
 * The same computation over an explicit range of days.
 *
 * Split out for `/patches`, which asks what a brawler's rate was in the two
 * weeks *before* an update as well as the two weeks after — a question a
 * trailing window cannot express. Everything else about the scoring is
 * identical and deliberately shared: a patch page that computed win rates its
 * own way would disagree with the tier list about the same fortnight, and the
 * disagreement would be invisible.
 *
 * `lt` is exclusive, so two adjacent ranges never double-count the boundary
 * day.
 */
async function computeBrawlerStatsIn(
  days: { gte: Date; lt?: Date },
  windowDays: number,
  mode?: string,
  format: TierFormat = 'ranked',
  /** A Ranked bracket id (lib/rank-brackets); omitted for every rank. */
  bracket?: number,
): Promise<BrawlerStatRow[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const scope = {
      day: days,
      battleType: battleTypeFilter(format),
      ...(mode ? { mode } : {}),
      // Only meaningful on Ranked, where the roll-up records it. Each mode's
      // baseline below is then the bracket's own, which is the point: a
      // Diamond lobby's average is not a Masters lobby's.
      ...(bracket && format === 'ranked' ? { rankBracket: bracket } : {}),
    };

    // `mode` and `rank` are grouped so showdown placements can be folded into
    // wins and losses, and so each mode can be scored against its own
    // baseline. Both are only load-bearing on the trophy side; Ranked is 3v3
    // throughout, where `rank` is always null and the modes sit within a point
    // or two of each other.
    const [allGroups, resultGroups, totalAgg] = await Promise.all([
      prisma.battleDailyStat.groupBy({
        by: ['brawlerId', 'brawlerName'],
        where: scope,
        _sum: { battles: true },
      }),
      prisma.battleDailyStat.groupBy({
        by: ['brawlerId', 'brawlerName', 'result', 'rank', 'mode'],
        where: scope,
        _sum: { battles: true },
      }),
      prisma.battleDailyStat.aggregate({ where: scope, _sum: { battles: true } }),
    ]);
    const totalBattles = totalAgg._sum.battles ?? 0;

    // Wins and losses twice over: once per (brawler, mode) and once per mode
    // across every brawler. The second is what each brawler is measured
    // against.
    type Tally = { wins: number; losses: number };
    const byBrawlerMode = new Map<string, Tally>();
    const byMode = new Map<string, Tally>();
    const names = new Map<number, string>();

    for (const group of resultGroups) {
      names.set(group.brawlerId, group.brawlerName);

      const winRank = SHOWDOWN_WIN_RANK[group.mode];
      const count = group._sum.battles ?? 0;
      let wins = 0;
      let losses = 0;

      if (group.result === 'victory') wins = count;
      else if (group.result === 'defeat') losses = count;
      else if (group.result === 'rank' && winRank !== undefined && group.rank !== null) {
        if (group.rank <= winRank) wins = count;
        else losses = count;
      } else continue; // draws, and placements in modes with no win cut-off

      const key = `${group.brawlerId}\u0000${group.mode}`;
      const cell = byBrawlerMode.get(key) ?? { wins: 0, losses: 0 };
      cell.wins += wins;
      cell.losses += losses;
      byBrawlerMode.set(key, cell);

      const modeTotal = byMode.get(group.mode) ?? { wins: 0, losses: 0 };
      modeTotal.wins += wins;
      modeTotal.losses += losses;
      byMode.set(group.mode, modeTotal);
    }

    let popWins = 0;
    let popDecided = 0;
    for (const total of byMode.values()) {
      popWins += total.wins;
      popDecided += total.wins + total.losses;
    }
    const globalBaseline = popDecided > 0 ? popWins / popDecided : null;

    const modeBaseline = new Map(
      [...byMode].map(([mode_, total]) => {
        const decided = total.wins + total.losses;
        return [mode_, decided > 0 ? total.wins / decided : globalBaseline] as const;
      }),
    );

    // Fold the per-mode cells back up per brawler, carrying the battles each
    // mode contributed so the baseline can follow the brawler's own mix.
    const perBrawler = new Map<number, Tally & { expectedWins: number }>();
    for (const [key, cell] of byBrawlerMode) {
      const [idPart, mode_] = key.split('\u0000');
      const brawlerId = Number(idPart);
      const acc = perBrawler.get(brawlerId) ?? { wins: 0, losses: 0, expectedWins: 0 };
      acc.wins += cell.wins;
      acc.losses += cell.losses;
      acc.expectedWins +=
        (cell.wins + cell.losses) * (modeBaseline.get(mode_) ?? globalBaseline ?? 0.5);
      perBrawler.set(brawlerId, acc);
    }

    const usage = new Map(
      allGroups.map((g) => [g.brawlerId, { name: g.brawlerName, total: g._sum.battles ?? 0 }]),
    );
    const ids = new Set([...usage.keys(), ...perBrawler.keys()]);
    const snapshotDate = toIsoDate(new Date());

    return [...ids].map((brawlerId) => {
      const all = usage.get(brawlerId);
      const acc = perBrawler.get(brawlerId);
      const decided = acc ? acc.wins + acc.losses : 0;

      return {
        brawlerId,
        brawlerName: all?.name ?? names.get(brawlerId) ?? `Brawler ${brawlerId}`,
        snapshotDate,
        winRate: decided > 0 ? acc!.wins / decided : null,
        // Not the sample-wide mean but this brawler's own: the win rate its
        // mode mix would produce at exactly average performance. A showdown
        // main is judged against showdown, where finishing top 4 of 10 caps
        // the ceiling near 40%, and a Brawl Ball main against Brawl Ball,
        // where this cohort wins closer to 78%. One number for both put every
        // showdown brawler at the bottom of the ladder list.
        baselineWinRate: decided > 0 ? acc!.expectedWins / decided : globalBaseline,
        usageRate: totalBattles > 0 && all ? all.total / totalBattles : null,
        avgTrophies: null,
        avgRank: null,
        sampleSize: all?.total ?? 0,
        decidedSampleSize: decided,
        ownerSampleSize: 0,
        windowDays,
      };
    });
  } catch (error) {
    swallow('computeBrawlerStatsIn', error);
    return [];
  }
}

/**
 * A brawler's standing in one tier list: the scored form of a `BrawlerStatRow`.
 *
 * `tier` is null below the sample floor rather than 'D'. The distinction
 * matters everywhere this is read — "we have not measured this" and "we
 * measured this and it is bad" are different claims, and collapsing them was
 * how the old page ended up implying the second about brawlers it had 3
 * battles for.
 */
export interface ScoredBrawler {
  brawlerId: number;
  brawlerName: string;
  /**
   * The mode-adjusted win rate, as published on the page.
   *
   * Not the number the score is built from since 2026-09-24 — that is this
   * blended with `skillEdge`, which `blendStrength` does. The published figure
   * stays the plain adjusted rate because it is the one with a plain meaning.
   */
  normalizedWinRate: number | null;
  metaScore: number | null;
  tier: Tier | null;
  usageRate: number | null;
  winRate: number | null;
  baselineWinRate: number | null;
  decidedSampleSize: number;
  /**
   * The skill-controlled correction folded into the score, in win-rate points.
   * Null when too few players carry the brawler to measure one.
   */
  skillEdge: number | null;
}

/** Applies the scoring pipeline to raw rows. Pure; no artwork, no database. */
export function scoreBrawlers(
  rows: BrawlerStatRow[],
  format: TierFormat,
  /**
   * Skill-controlled edges by brawler id. Optional so a caller without them
   * scores exactly as it did before rather than differently — see
   * `getScoredRoster`, which is what every page should use.
   */
  edges?: Map<number, SkillEdge>,
): ScoredBrawler[] {
  return rows.map((row) => {
    const normalizedWinRate = normalizeWinRate(
      row.winRate,
      row.baselineWinRate,
      row.decidedSampleSize,
    );
    const edge = edges?.get(row.brawlerId)?.edge ?? null;
    const score = metaScore(normalizedWinRate, row.usageRate, format, edge);
    const rated =
      normalizedWinRate !== null && row.decidedSampleSize >= MIN_SAMPLE_FOR_TIER;

    return {
      brawlerId: row.brawlerId,
      brawlerName: row.brawlerName,
      normalizedWinRate,
      metaScore: score,
      tier: rated ? (assignTierFromScore(score) ?? 'D') : null,
      usageRate: row.usageRate,
      winRate: row.winRate,
      baselineWinRate: row.baselineWinRate,
      decidedSampleSize: row.decidedSampleSize,
      skillEdge: edge,
    };
  });
}

/**
 * The scored roster, with the skill-controlled correction applied.
 *
 * Every page that renders a tier list should call this rather than fetching
 * rows and scoring them itself. Two pages scoring the same window differently
 * is the failure this exists to prevent, and it is invisible: both render a
 * complete, plausible list.
 */
export async function getScoredRoster(
  windowDays: number,
  mode: string | undefined,
  format: TierFormat,
  bracket?: number,
): Promise<ScoredBrawler[]> {
  const [rows, edges] = await Promise.all([
    getBrawlerStatsForWindow(windowDays, mode, format, bracket),
    getSkillEdge(format).catch(() => new Map<number, SkillEdge>()),
  ]);
  return scoreBrawlers(rows, format, edges);
}

/**
 * One roster over several Ranked brackets (2026-11-23: the videos read Mythic
 * and up, not every rank): each bracket's rows from the same cached reads the
 * bracket pages use, merged (lib/bracket-merge), then scored like any other.
 * With `days`, an explicit range instead of a trailing window, for the
 * day-by-day race; those read the sampled picks rather than whole lineups.
 */
export async function getScoredRosterForBrackets(
  windowDays: number,
  brackets: number[],
  days?: { gte: Date; lt?: Date },
): Promise<ScoredBrawler[]> {
  const [sets, edges] = await Promise.all([
    Promise.all(
      brackets.map((b) =>
        days ? computeBrawlerStatsIn(days, windowDays, undefined, 'ranked', b) : getBrawlerStatsForWindow(windowDays, undefined, 'ranked', b),
      ),
    ),
    getSkillEdge('ranked').catch(() => new Map<number, SkillEdge>()),
  ]);
  return scoreBrawlers(mergeBracketRows(sets), 'ranked', edges);
}

/**
 * The current tier list keyed by brawler id, for pages that need to look up a
 * few brawlers rather than render the whole ranking — the profile page joining
 * a player's roster against the meta, mainly.
 */
export const getMetaIndex = cache(
  async (
    format: TierFormat = 'ranked',
    windowDays = 7,
  ): Promise<Map<number, ScoredBrawler>> => {
    const scored = await getScoredRoster(windowDays, undefined, format);
    return new Map(scored.map((entry) => [entry.brawlerId, entry]));
  },
);

/**
 * Elo every account is placed at when a Ranked season resets.
 *
 * Sitting on it means "has not played this season", not "is ranked last", so
 * the board excludes it rather than filling up with tied 750s.
 */
const RANKED_RESET_ELO = 750;

/** A player's Ranked standing, for the Ranked board. */
export interface RankedStanding {
  tag: string;
  name: string | null;
  iconId: number | null;
  trophies: number | null;
  elo: number;
  rankName: string | null;
  peakElo: number;
  peakRankName: string | null;
}

/**
 * Top sampled players by *current* Ranked elo.
 *
 * There is no upstream equivalent: the game API publishes trophy leaderboards
 * for players, clubs and individual brawlers, but nothing for Ranked. This is
 * assembled from the standing recorded on each sample, so it ranks the pool we
 * have seen rather than the world — the page says as much rather than dressing
 * it up as global.
 *
 * Ordered on the live season standing, matching what the trophy board does:
 * a leaderboard answers "who is on top now". The all-time peak is carried
 * alongside each row rather than used for ordering, because it is context
 * about the player rather than their current position. The consequence is that
 * the board thins out just after a season reset, when most of the pool sits at
 * the 750 floor — which is the same thing the in-game ladder does.
 */
async function compute_getRankedLeaderboard(
  limit = 100,
): Promise<{ players: RankedStanding[]; pool: number }> {
  const prisma = getPrisma();
  if (!prisma) return { players: [], pool: 0 };

  try {
    const rows = await prisma.sampledPlayer.findMany({
      // The reset floor is 750 and everyone lands there, so it is not a
      // standing anyone climbed to — requiring more than it keeps the board to
      // players who have actually played this season.
      where: { rankedElo: { gt: RANKED_RESET_ELO } },
      orderBy: [{ rankedElo: 'desc' }, { highestRankedElo: 'desc' }],
      take: limit,
      select: {
        tag: true,
        name: true,
        iconId: true,
        trophies: true,
        rankedElo: true,
        rankedRankName: true,
        highestRankedElo: true,
        highestRankedRankName: true,
      },
    });

    // The pool this ranks, which is not the same as the number of rows shown.
    const pool = await prisma.sampledPlayer.count({
      where: { rankedElo: { gt: RANKED_RESET_ELO } },
    });

    return {
      pool,
      players: rows.map((row) => ({
        tag: row.tag,
        name: row.name && stripGameMarkup(row.name),
        iconId: row.iconId,
        trophies: row.trophies,
        elo: row.rankedElo ?? 0,
        rankName: row.rankedRankName,
        peakElo: row.highestRankedElo ?? 0,
        peakRankName: row.highestRankedRankName,
      })),
    };
  } catch (error) {
    swallow('compute_getRankedLeaderboard', error);
    return { players: [], pool: 0 };
  }
}

/** One cosmetic and how much of the sampled population is wearing it. */
export interface CosmeticUsage {
  id: number;
  name: string;
  /** For skins: which brawler it belongs to. */
  brawlerId?: number;
  brawlerName?: string;
  /** Sampled slots using it. */
  users: number;
  /** Fraction 0-1 of all comparable slots. */
  share: number;
}

/**
 * How many days back a cosmetic reading still counts as current.
 *
 * The sampler walks a least-recently-sampled queue, so a single day would rank
 * whoever happened to be sampled that morning. It now covers the whole pool
 * comfortably within a day, so a week is ample — and it keeps this inside the
 * snapshot retention window, which is set by storage rather than by this query.
 * The `DISTINCT ON` below takes only the newest row per player-brawler anyway,
 * so extra depth costs scan time and buys nothing.
 */
const COSMETIC_WINDOW_DAYS = 7;

/**
 * The most-worn skins across the sampled population.
 *
 * Base skins are excluded from the ranking but *not* from the denominator: a
 * skin worn by 3% of players is a claim about all players, including the ones
 * wearing nothing. Dropping the default from both halves would inflate every
 * share by however many people never bought a skin, which on this dataset is
 * most of them.
 *
 * Counted from each player's most recent snapshot per brawler, so a player who
 * has been sampled thirty times still contributes one vote per brawler.
 */
/** One skin on a brawler, and how much of that brawler's playerbase equips it. */
export interface BrawlerSkinUsage {
  id: number;
  name: string;
  users: number;
  /** Share of players who own this brawler, not of the whole population. */
  share: number;
  /** The skin the brawler ships with, which carries the brawler's own name. */
  isDefault: boolean;
}

/**
 * Which skins the owners of one brawler actually equip.
 *
 * The denominator is the point. `getSkinUsage` ranks skins across the whole
 * game and divides by every player-brawler pair, which is the right question
 * for a leaderboard and the wrong one here: "2% of all accounts" says nothing
 * about whether a Shelly skin is popular. This divides by the people who own
 * *this* brawler, so the number reads as "of players who have Shelly".
 *
 * The default skin is kept rather than filtered out. Globally it would swamp
 * the ranking, which is why the leaderboard drops it; per brawler it is the
 * baseline every other skin is competing with, and usually the honest answer
 * to "what do people actually use".
 *
 * Snapshots are a rotating sample (SNAPSHOT_SAMPLE_RATE), so this is a survey
 * of a quarter of the pool rather than a census -- fine for shares, which is
 * all it reports.
 */
async function compute_getBrawlerSkins(brawlerId: number): Promise<BrawlerSkinUsage[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(COSMETIC_WINDOW_DAYS);

    const rows = await prisma.$queryRaw<
      { skin_id: number; skin_name: string; brawler_name: string; users: bigint }[]
    >`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag)
               player_tag, skin_id, skin_name, brawler_name
        FROM player_brawler_snapshots
        WHERE snapshot_date >= ${since}
          AND brawler_id = ${brawlerId}
          AND skin_id IS NOT NULL
        ORDER BY player_tag, snapshot_date DESC
      )
      SELECT skin_id, skin_name, max(brawler_name) AS brawler_name, COUNT(*) AS users
      FROM latest
      GROUP BY skin_id, skin_name
      ORDER BY users DESC
    `;

    const owners = rows.reduce((sum, row) => sum + Number(row.users), 0);
    if (owners === 0) return [];

    return rows.map((row) => {
      const name = row.skin_name.replace(/\s+/g, ' ').trim();
      return {
        id: row.skin_id,
        name,
        users: Number(row.users),
        share: Number(row.users) / owners,
        isDefault: name.toUpperCase() === row.brawler_name.trim().toUpperCase(),
      };
    });
  } catch (error) {
    swallow('compute_getBrawlerSkins', error);
    return [];
  }
}

/**
 * Every skin the sample has seen, not just the top of the board.
 *
 * `getSkinUsage` answers "what is popular right now" in twenty rows; this
 * answers "what exists, and does anyone use it", which is a different page and
 * a much longer list -- around 1,200 skins across the roster.
 *
 * Defaults are excluded, matching the leaderboard: the skin carrying the
 * brawler's own name is not something anyone acquired, and per-brawler
 * adoption is already answered by `getBrawlerSkins`.
 *
 * Shares are of all sampled player-brawler slots, so they are directly
 * comparable between skins of different brawlers -- which is the comparison a
 * catalogue is for.
 */
async function compute_getSkinCatalogue(): Promise<CosmeticUsage[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(COSMETIC_WINDOW_DAYS);

    const rows = await prisma.$queryRaw<
      { skin_id: number; skin_name: string; brawler_id: number; brawler_name: string; users: bigint }[]
    >`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag, brawler_id)
               player_tag, brawler_id, brawler_name, skin_id, skin_name
        FROM player_brawler_snapshots
        WHERE snapshot_date >= ${since} AND skin_id IS NOT NULL
        ORDER BY player_tag, brawler_id, snapshot_date DESC
      )
      SELECT skin_id, skin_name, brawler_id, max(brawler_name) AS brawler_name, COUNT(*) AS users
      FROM latest
      WHERE upper(regexp_replace(skin_name, '\s+', ' ', 'g')) <> upper(brawler_name)
      GROUP BY skin_id, skin_name, brawler_id
      ORDER BY users DESC
    `;

    const [{ total }] = await prisma.$queryRaw<{ total: bigint }[]>`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag, brawler_id) player_tag, brawler_id
        FROM player_brawler_snapshots
        WHERE snapshot_date >= ${since} AND skin_id IS NOT NULL
        ORDER BY player_tag, brawler_id, snapshot_date DESC
      )
      SELECT COUNT(*) AS total FROM latest
    `;
    const denominator = Number(total) || 1;

    return rows.map((row) => ({
      id: row.skin_id,
      name: row.skin_name.replace(/\s+/g, ' ').trim(),
      brawlerId: row.brawler_id,
      brawlerName: row.brawler_name.replace(/\s+/g, ' ').trim(),
      users: Number(row.users),
      share: Number(row.users) / denominator,
    }));
  } catch (error) {
    swallow('compute_getSkinCatalogue', error);
    return [];
  }
}

/**
 * Every profile icon the sample has seen.
 *
 * Unlike skins these have artwork -- `playerIconUrl` resolves any id -- so the
 * catalogue can actually show them. The icon lives on the account rather than
 * per brawler, so the denominator is sampled players.
 */
async function compute_getIconCatalogue(): Promise<CosmeticUsage[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const groups = await prisma.sampledPlayer.groupBy({
      by: ['iconId'],
      where: { iconId: { not: null } },
      _count: { _all: true },
      orderBy: { _count: { iconId: 'desc' } },
    });

    const total = groups.reduce((sum, group) => sum + group._count._all, 0);
    if (total === 0) return [];

    return groups.map((group) => ({
      id: group.iconId!,
      name: `Icon #${group.iconId}`,
      users: group._count._all,
      share: group._count._all / total,
    }));
  } catch (error) {
    swallow('compute_getIconCatalogue', error);
    return [];
  }
}

async function compute_getSkinUsage(limit = 20): Promise<CosmeticUsage[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(COSMETIC_WINDOW_DAYS);

    const rows = await prisma.$queryRaw<
      { skin_id: number; skin_name: string; brawler_id: number; brawler_name: string; users: bigint }[]
    >`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag, brawler_id)
               player_tag, brawler_id, brawler_name, skin_id, skin_name
        FROM player_brawler_snapshots
        WHERE snapshot_date >= ${since} AND skin_id IS NOT NULL
        ORDER BY player_tag, brawler_id, snapshot_date DESC
      )
      SELECT skin_id, skin_name, brawler_id, brawler_name, COUNT(*) AS users
      FROM latest
      -- The default skin carries the brawler's own name. Excluded from the
      -- ranking, still counted in the total below.
      WHERE upper(regexp_replace(skin_name, '\s+', ' ', 'g')) <> upper(brawler_name)
      GROUP BY skin_id, skin_name, brawler_id, brawler_name
      ORDER BY users DESC
      LIMIT ${limit}
    `;

    const [{ total }] = await prisma.$queryRaw<{ total: bigint }[]>`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag, brawler_id) player_tag, brawler_id
        FROM player_brawler_snapshots
        WHERE snapshot_date >= ${since} AND skin_id IS NOT NULL
        ORDER BY player_tag, brawler_id, snapshot_date DESC
      )
      SELECT COUNT(*) AS total FROM latest
    `;

    const denominator = Number(total) || 1;

    return rows.map((row) => ({
      id: row.skin_id,
      name: row.skin_name.replace(/\s+/g, ' ').trim(),
      brawlerId: row.brawler_id,
      brawlerName: row.brawler_name,
      users: Number(row.users),
      share: Number(row.users) / denominator,
    }));
  } catch (error) {
    swallow('compute_getSkinUsage', error);
    return [];
  }
}

/**
 * The most-worn profile icons.
 *
 * Simpler than skins: the icon lives on the account rather than per brawler,
 * and `sampled_players` already holds one row per player, so the latest reading
 * is just the column. No default to exclude — every account has one.
 */
async function compute_getIconUsage(limit = 12): Promise<CosmeticUsage[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const groups = await prisma.sampledPlayer.groupBy({
      by: ['iconId'],
      where: { iconId: { not: null } },
      _count: { _all: true },
      orderBy: { _count: { iconId: 'desc' } },
      take: limit,
    });

    const total = await prisma.sampledPlayer.count({ where: { iconId: { not: null } } });
    if (total === 0) return [];

    return groups.map((group) => ({
      id: group.iconId!,
      name: `Icon #${group.iconId}`,
      users: group._count._all,
      share: group._count._all / total,
    }));
  } catch (error) {
    swallow('compute_getIconUsage', error);
    return [];
  }
}

/**
 * Modes with enough sampled battles to be worth offering as a tier-list filter,
 * most-played first. Returned from the data rather than hard-coded so a mode
 * leaving rotation drops out on its own.
 *
 * Scoped to the format, because the two rotations barely overlap: Ranked is six
 * 3v3 modes, while the ladder adds showdown, duels, wipeout and the rest. The
 * unscoped version offered Solo Showdown on a Ranked-only ranking, which could
 * only ever come back empty.
 */
async function computeFilterableModes(
  // Inside ROLLUP_RETENTION_DAYS: asking for more than is kept would quietly
  // narrow to whatever exists, which is fine but hides the real window.
  windowDays = 21,
  minBattles = 150,
  format: TierFormat = 'ranked',
): Promise<{ mode: string; battles: number }[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(windowDays);
    const groups = await prisma.battleDailyStat.groupBy({
      by: ['mode'],
      where: { day: { gte: since }, battleType: battleTypeFilter(format) },
      _sum: { battles: true },
    });

    return groups
      .map((g) => ({ mode: g.mode, battles: g._sum.battles ?? 0 }))
      // Event variants filed apart since 2026-11-06 are not listed yet (lib/battle-mode).
      .filter((m) => m.battles >= minBattles && isListedMode(m.mode))
      .sort((a, b) => b.battles - a.battles);
  } catch (error) {
    swallow('computeFilterableModes', error);
    return [];
  }
}

/* ------------------------------ ability choice ----------------------------- */

/**
 * Which star power or gadget players buy first, and how it performs.
 *
 * The game API never reports an equipped loadout, so a direct usage rate is
 * not obtainable. This is the next best thing, and it is a real measurement
 * rather than a proxy: a player who owns exactly *one* of a brawler's two star
 * powers has chosen that one, and every battle they play on that brawler is
 * played with it. Both halves of that are already recorded, so the join costs
 * nothing new.
 *
 * The comparison is better than an ownership split, and it is still not a
 * controlled one. Everyone counted here owns exactly one, so both groups are
 * equally invested in the brawler — but *which* one they bought is their own
 * choice, and people who choose an aggressive gadget may play aggressively,
 * may be newer, may follow a particular guide. Owning one option does not make
 * two groups otherwise comparable.
 *
 * So the win rate here is the rate *among the players who chose that option*.
 * It measures the choice and the chooser together, and nothing in this data
 * separates them. Read as "how it has gone for people who bought this", not as
 * "what this ability does to your win rate".
 *
 * It has data precisely when the question is live. On a brawler released years
 * ago almost everyone owns both, so there is nothing to measure, but nobody is
 * asking which to buy either. On a recent one the split is wide open: Wendy
 * had over nine hundred attributable battles within three weeks of release.
 */
export interface AbilityChoice {
  itemId: number;
  /** Players who own this one and not the other. */
  choosers: number;
  /** 0-1 share of single-option owners who picked this one. */
  share: number;
  /** Win rate in their battles, or null below the sample floor. */
  winRate: number | null;
  decidedSampleSize: number;
}

export interface BrawlerAbilityChoices {
  starPowers: AbilityChoice[];
  gadgets: AbilityChoice[];
  /** Total players contributing a first-purchase choice. */
  sampleSize: number;
  /**
   * How much weight the split carries.
   *
   * "high" is a brawler people are actively deciding about, where the players
   * who own one are a real share of all owners. "low" is an established one
   * where nearly everyone owns both, so the few who do not are a small,
   * self-selected group and the split is indicative at best.
   */
  confidence: MapConfidence;
}

/**
 * Floor for publishing a first-purchase split.
 *
 * Five is the lowest count that can express a preference at all, and it covers
 * the roster: measured across the pool, all 106 brawlers clear it for star
 * powers and 104 for gadgets. Below it the section still appears and says it
 * has nothing yet, so a reader never has to wonder whether a missing block
 * means "no data" or "no section".
 *
 * Thin samples are not hidden, they are labelled. An established brawler's
 * single-owners are a small and self-selected slice, and the confidence chip
 * says so, which is more useful than an empty section: a reader can see both
 * the number and how much to trust it.
 */
const MIN_CHOOSERS = 5;

/** How much of the playerbase is still choosing, for the confidence label. */
const CHOOSER_SHARE_LIVE = 0.15;

/** Below this many battles a win rate is noise, so it is withheld. */
const MIN_BATTLES_FOR_ABILITY_WIN_RATE = 40;

/** One answer counted: an ability, who owns only that one, and their record. */
interface AbilityChoiceRow {
  kind: string;
  item_id: number;
  choosers: bigint;
  wins: bigint;
  decided: bigint;
  owners: bigint;
}

/** One brawler's counted rows as the section the page shows, or null. */
function abilityChoicesFrom(rows: AbilityChoiceRow[]): BrawlerAbilityChoices | null {
  const owners = Number(rows[0]?.owners ?? 0);

  const build = (kind: string): AbilityChoice[] => {
    const forKind = rows.filter((row) => row.kind === kind);
    const total = forKind.reduce((sum, row) => sum + Number(row.choosers), 0);

    // Both gates: enough people to measure, and enough of the playerbase for
    // them to represent it.
    if (total < MIN_CHOOSERS) return [];

    return forKind
      .map((row) => {
        const decided = Number(row.decided);
        return {
          itemId: row.item_id,
          choosers: Number(row.choosers),
          share: Number(row.choosers) / total,
          winRate:
            decided >= MIN_BATTLES_FOR_ABILITY_WIN_RATE
              ? Number(row.wins) / decided
              : null,
          decidedSampleSize: decided,
        };
      })
      .sort((a, b) => b.share - a.share);
  };

  const starPowers = build('starPower');
  const gadgets = build('gadget');
  if (starPowers.length === 0 && gadgets.length === 0) return null;

  const sampleSize =
    starPowers.reduce((sum, c) => sum + c.choosers, 0) +
    gadgets.reduce((sum, c) => sum + c.choosers, 0);

  // Both halves matter: how many people were measured, and whether they are
  // a live slice of the playerbase or the stragglers.
  const share = owners > 0 ? sampleSize / (owners * 2) : 0;
  const confidence: MapConfidence =
    share >= CHOOSER_SHARE_LIVE && sampleSize >= 60
      ? 'high'
      : sampleSize >= 40
        ? 'medium'
        : 'low';

  return { starPowers, gadgets, sampleSize, confidence };
}

/**
 * Every brawler's ability choices in one pass (2026-12-11), for the precompute
 * job: the same cure as `computeAllBrawlerBuffies`, for the same illness. The
 * per-brawler query reads ~100k scattered rows of a 4 GB table. After a deploy
 * emptied the cache, ten of them ran side by side for over four minutes each
 * and kept the disk, and the load, high for the whole time.
 *
 * Battles are joined only for players who own exactly one ability of a kind,
 * which is a small share of the roll-up.
 */
async function computeAllBrawlerAbilityChoices(windowDays = 21): Promise<Record<number, BrawlerAbilityChoices>> {
  const prisma = getPrisma();
  if (!prisma) return {};
  const since = windowStartUtc(windowDays);
  const rows = await prisma.$queryRaw<(AbilityChoiceRow & { brawler_id: number })[]>`
    WITH latest AS MATERIALIZED (
      SELECT DISTINCT ON (brawler_id, player_tag)
             brawler_id, player_tag, star_power_ids, gadget_ids
      FROM player_brawler_snapshots
      WHERE snapshot_date >= ${since}
      ORDER BY brawler_id, player_tag, snapshot_date DESC
    ),
    owners AS (
      SELECT brawler_id, COUNT(*) AS owners FROM latest GROUP BY brawler_id
    ),
    picked AS MATERIALIZED (
      SELECT brawler_id, player_tag, 'starPower' AS kind, star_power_ids[1] AS item_id
      FROM latest WHERE cardinality(star_power_ids) = 1
      UNION ALL
      SELECT brawler_id, player_tag, 'gadget' AS kind, gadget_ids[1] AS item_id
      FROM latest WHERE cardinality(gadget_ids) = 1
    ),
    battles AS (
      SELECT d.brawler_id, d.player_tag, SUM(d.wins) AS wins, SUM(d.decided) AS decided
      FROM player_battle_daily d
      JOIN (SELECT DISTINCT brawler_id, player_tag FROM picked) p
        ON p.brawler_id = d.brawler_id AND p.player_tag = d.player_tag
      WHERE d.day >= ${since}
      GROUP BY d.brawler_id, d.player_tag
    )
    SELECT p.brawler_id, p.kind, p.item_id,
           COUNT(*) AS choosers,
           COALESCE(SUM(b.wins), 0) AS wins,
           COALESCE(SUM(b.decided), 0) AS decided,
           MAX(o.owners) AS owners
    FROM picked p
    JOIN owners o ON o.brawler_id = p.brawler_id
    LEFT JOIN battles b ON b.brawler_id = p.brawler_id AND b.player_tag = p.player_tag
    GROUP BY p.brawler_id, p.kind, p.item_id
  `;
  const byBrawler = new Map<number, AbilityChoiceRow[]>();
  for (const row of rows) byBrawler.set(row.brawler_id, [...(byBrawler.get(row.brawler_id) ?? []), row]);
  const out: Record<number, BrawlerAbilityChoices> = {};
  for (const [brawlerId, list] of byBrawler) {
    const choices = abilityChoicesFrom(list);
    if (choices) out[brawlerId] = choices;
  }
  return out;
}

/**
 * "Worth buying?" for every brawler in one pass (2026-12-17, the Bubble's
 * Builds tab): each player at power 11 on a brawler, as last seen this week,
 * with their hypercharge and Buffie flags, their trophy band on it, and their
 * results on it over three weeks from the roll-up. lib/upgrade-worth compares
 * owners with the rest band by band. Measured at 47 s on the live tables
 * (2026-12-17), so it runs only in the precompute job, never on a page.
 */
async function computeAllUpgradeWorth(): Promise<Record<number, Partial<Record<WorthKind, Worth>>>> {
  const prisma = getPrisma();
  if (!prisma) return {};
  const seen = windowStartUtc(7);
  const played = windowStartUtc(21);
  const rows = await prisma.$queryRaw<{ brawler_id: number; band: number; hc: boolean; bg: boolean; bs: boolean; bh: boolean; players: bigint; wins: bigint; decided: bigint }[]>`
    WITH latest AS MATERIALIZED (
      SELECT DISTINCT ON (brawler_id, player_tag)
             brawler_id, player_tag, trophies, cardinality(hyper_charge_ids) > 0 AS hc,
             buffie_gadget AS bg, buffie_star_power AS bs, buffie_hyper_charge AS bh
      FROM player_brawler_snapshots
      WHERE snapshot_date >= ${seen} AND power = 11
      ORDER BY brawler_id, player_tag, snapshot_date DESC
    ),
    battles AS (
      SELECT d.brawler_id, d.player_tag, SUM(d.wins) AS wins, SUM(d.decided) AS decided
      FROM player_battle_daily d
      JOIN latest l ON l.brawler_id = d.brawler_id AND l.player_tag = d.player_tag
      WHERE d.day >= ${played}
      GROUP BY 1, 2
    )
    SELECT l.brawler_id, LEAST(l.trophies / 250, 4)::int AS band, l.hc, l.bg, l.bs, l.bh,
           COUNT(*) AS players, SUM(b.wins) AS wins, SUM(b.decided) AS decided
    FROM latest l
    JOIN battles b ON b.brawler_id = l.brawler_id AND b.player_tag = l.player_tag
    GROUP BY 1, 2, 3, 4, 5, 6
  `;
  return upgradeWorth(
    rows.map((r) => ({
      brawlerId: r.brawler_id,
      band: r.band,
      hc: r.hc,
      bg: r.bg,
      bs: r.bs,
      bh: r.bh,
      players: Number(r.players),
      wins: Number(r.wins),
      decided: Number(r.decided),
    })),
  );
}

/** "Worth buying?" for every brawler, from the precompute job only: null until it has run. */
export async function getUpgradeWorth(): Promise<Record<number, Partial<Record<WorthKind, Worth>>> | null> {
  return precomputed<Record<number, Partial<Record<WorthKind, Worth>>>>('upgrade-worth:21');
}

async function compute_getBrawlerAbilityChoices(
  brawlerId: number,
  windowDays = 21,
): Promise<BrawlerAbilityChoices | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const since = windowStartUtc(windowDays);

    const rows = await prisma.$queryRaw<AbilityChoiceRow[]>`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag)
               player_tag, star_power_ids, gadget_ids
        FROM player_brawler_snapshots
        WHERE brawler_id = ${brawlerId} AND snapshot_date >= ${since}
        ORDER BY player_tag, snapshot_date DESC
      ),
      -- Only players who own exactly one, so the choice is unambiguous.
      picked AS (
        SELECT player_tag, 'starPower' AS kind, star_power_ids[1] AS item_id
        FROM latest WHERE cardinality(star_power_ids) = 1
        UNION ALL
        SELECT player_tag, 'gadget' AS kind, gadget_ids[1] AS item_id
        FROM latest WHERE cardinality(gadget_ids) = 1
      ),
      -- From the per-player roll-up rather than the battles themselves: this
      -- window is 21 days and raw rows now live three. The roll-up already
      -- carries wins and decided per (player, brawler, day), which is exactly
      -- the grain this CTE was building.
      battles AS (
        SELECT player_tag,
               SUM(wins) AS wins,
               SUM(decided) AS decided
        FROM player_battle_daily
        WHERE brawler_id = ${brawlerId} AND day >= ${since}
        GROUP BY player_tag
      )
      SELECT p.kind, p.item_id,
             COUNT(*) AS choosers,
             COALESCE(SUM(b.wins), 0) AS wins,
             COALESCE(SUM(b.decided), 0) AS decided,
             (SELECT COUNT(*) FROM latest) AS owners
      FROM picked p
      LEFT JOIN battles b ON b.player_tag = p.player_tag
      GROUP BY p.kind, p.item_id
    `;

    return abilityChoicesFrom(rows);
  } catch (error) {
    swallow('compute_getBrawlerAbilityChoices', error);
    return null;
  }
}

/* --------------------------------- buffies -------------------------------- */

/**
 * Which of a brawler's three buffies exist, derived from who owns them.
 *
 * Buffies are the one part of a loadout nothing describes. The official
 * catalogue does not list them at all — they appear only as three booleans on
 * a *player's* brawler — and there is no buffie endpoint on the artwork mirror
 * either. So what a buffie does cannot be shown; whether one exists can, and
 * that falls straight out of the snapshots the popular-build percentages
 * already use.
 *
 * Reported as existence rather than as a percentage, deliberately. A buffie is
 * binary and permanent — there is nothing to choose between and nothing to
 * equip — so an ownership share says something about how long the buffie has
 * been out and nothing at all about the brawler. The only question the data can
 * answer is "does this exist yet", so that is the only question it is asked.
 */
export interface BrawlerBuffies {
  /** Sampled players who own this brawler. */
  owners: number;
  gadget: boolean;
  starPower: boolean;
  hyperCharge: boolean;
  /** True when none of the three has been released for this brawler. */
  none: boolean;
}

/**
 * Share of owners that has to hold a buffie before it counts as released.
 *
 * Not zero: one stray row — a mis-sampled account, a mid-write snapshot —
 * should not flip a brawler to "released". The real distribution is nowhere
 * near this line: measured across the pool, a released buffie sits around
 * 65–90% of owners and an unreleased one at a flat 0%.
 */
const BUFFIE_RELEASED_SHARE = 0.02;

/** Below this many owners the sample cannot say either way. */
const MIN_OWNERS_FOR_BUFFIES = 50;

/**
 * Every brawler's buffies in one pass (2026-10-23), for the precompute job.
 *
 * The per-brawler query below reads ~100k scattered rows of a multi-GB table,
 * and a deploy empties the in-app cache, so the first visits after one ran it
 * for 100 brawlers at once: on 2026-10-23 that held every database connection
 * for minutes. One sequential pass over the window, stored, costs less than
 * three of those.
 */
async function computeAllBrawlerBuffies(windowDays = 7): Promise<Record<number, BrawlerBuffies>> {
  const prisma = getPrisma();
  if (!prisma) return {};
  const since = windowStartUtc(windowDays);
  const rows = await prisma.$queryRaw<
    { brawler_id: number; owners: bigint; gadget: bigint; star_power: bigint; hyper_charge: bigint }[]
  >`
    WITH latest AS (
      SELECT DISTINCT ON (brawler_id, player_tag)
             brawler_id, buffie_gadget, buffie_star_power, buffie_hyper_charge
      FROM player_brawler_snapshots
      WHERE snapshot_date >= ${since}
      ORDER BY brawler_id, player_tag, snapshot_date DESC
    )
    SELECT brawler_id,
           COUNT(*) AS owners,
           COUNT(*) FILTER (WHERE buffie_gadget) AS gadget,
           COUNT(*) FILTER (WHERE buffie_star_power) AS star_power,
           COUNT(*) FILTER (WHERE buffie_hyper_charge) AS hyper_charge
    FROM latest
    GROUP BY brawler_id
  `;
  const out: Record<number, BrawlerBuffies> = {};
  for (const r of rows) {
    const owners = Number(r.owners);
    if (owners < MIN_OWNERS_FOR_BUFFIES) continue;
    const released = (count: bigint) => Number(count) / owners >= BUFFIE_RELEASED_SHARE;
    const gadget = released(r.gadget);
    const starPower = released(r.star_power);
    const hyperCharge = released(r.hyper_charge);
    out[r.brawler_id] = { owners, gadget, starPower, hyperCharge, none: !gadget && !starPower && !hyperCharge };
  }
  return out;
}

async function compute_getBrawlerBuffies(
  brawlerId: number,
  windowDays = 7,
): Promise<BrawlerBuffies | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const since = windowStartUtc(windowDays);

    // One row per player per brawler per day, so a player sampled repeatedly
    // would otherwise vote once per day. Counted from each player's most recent
    // snapshot, matching how skin usage is counted.
    const rows = await prisma.$queryRaw<
      { owners: bigint; gadget: bigint; star_power: bigint; hyper_charge: bigint }[]
    >`
      WITH latest AS (
        SELECT DISTINCT ON (player_tag)
               player_tag, buffie_gadget, buffie_star_power, buffie_hyper_charge
        FROM player_brawler_snapshots
        WHERE brawler_id = ${brawlerId} AND snapshot_date >= ${since}
        ORDER BY player_tag, snapshot_date DESC
      )
      SELECT COUNT(*) AS owners,
             COUNT(*) FILTER (WHERE buffie_gadget) AS gadget,
             COUNT(*) FILTER (WHERE buffie_star_power) AS star_power,
             COUNT(*) FILTER (WHERE buffie_hyper_charge) AS hyper_charge
      FROM latest
    `;

    const owners = Number(rows[0]?.owners ?? 0);
    if (owners < MIN_OWNERS_FOR_BUFFIES) return null;

    const released = (count: bigint | undefined) =>
      Number(count ?? 0) / owners >= BUFFIE_RELEASED_SHARE;

    const gadget = released(rows[0].gadget);
    const starPower = released(rows[0].star_power);
    const hyperCharge = released(rows[0].hyper_charge);

    return {
      owners,
      gadget,
      starPower,
      hyperCharge,
      none: !gadget && !starPower && !hyperCharge,
    };
  } catch (error) {
    swallow('compute_getBrawlerBuffies', error);
    return null;
  }
}

/* ----------------------- per-brawler meta breakdowns ---------------------- */

/**
 * Minimum decided battles before a brawler's record in one mode or on one map
 * is shown on its page.
 *
 * Higher than the per-map *eligibility* floor used by the map pages, because
 * this list is read the other way round — "where is this brawler good" invites
 * acting on the top row, and a four-battle top row is a coin flip wearing a
 * percentage sign.
 */
const MIN_SAMPLE_FOR_BRAWLER_SPLIT = 15;

/** One slice of a brawler's record: a mode, or a map within a mode. */
export interface BrawlerSplit {
  /** Mode id as the API reports it, e.g. "gemGrab". */
  mode: string;
  /** Null on a mode-level split. */
  mapName: string | null;
  eventId: number | null;
  winRate: number;
  /** Win rate re-centred on the same slice's own average, so slices compare. */
  score: number;
  decidedSampleSize: number;
}

/**
 * Where a brawler actually performs: its record per mode, and per map.
 *
 * Each slice is scored against *that slice's own* average rather than a global
 * one, for the same reason the mode picks are: modes are not equally winnable,
 * and a raw 34% in solo showdown is a better showing than a raw 48% in gem
 * grab. Without that, every showdown map sorts to the bottom of every brawler's
 * page and the list says nothing.
 */
async function compute_getBrawlerSplits(
  brawlerId: number,
  windowDays = 14,
): Promise<{ modes: BrawlerSplit[]; maps: BrawlerSplit[] }> {
  const prisma = getPrisma();
  const empty = { modes: [], maps: [] };
  if (!prisma) return empty;

  try {
    const since = windowStartUtc(windowDays);
    const where = { day: { gte: since } };

    // Both groupings cover every brawler, not just this one: the averages each
    // slice is scored against have to come from the whole population, or a
    // brawler would be measured against itself.
    const [modeGroups, mapGroups] = await Promise.all([
      prisma.battleDailyStat.groupBy({
        by: ['mode', 'brawlerId', 'result', 'rank'],
        where,
        _sum: { battles: true },
      }),
      prisma.battleDailyStat.groupBy({
        by: ['mode', 'mapName', 'eventId', 'brawlerId', 'result', 'rank'],
        where: { ...where, mapName: { not: null } },
        _sum: { battles: true },
      }),
    ]);

    type Tally = { wins: number; decided: number };
    const add = (into: Map<string, Tally>, key: string, wins: number, decided: number) => {
      const acc = into.get(key) ?? { wins: 0, decided: 0 };
      acc.wins += wins;
      acc.decided += decided;
      into.set(key, acc);
    };

    /**
     * Folds one grouping into "this brawler here" and "everyone here", keyed
     * the same way, so a slice's score is a difference of two numbers that
     * were counted identically.
     */
    function fold<G extends { mode: string; brawlerId: number; result: string; rank: number | null; _sum: { battles: number | null } }>(
      groups: G[],
      keyOf: (g: G) => string,
    ) {
      const mine = new Map<string, Tally>();
      const all = new Map<string, Tally>();

      for (const g of groups) {
        const n = g._sum.battles ?? 0;
        const winRank = SHOWDOWN_WIN_RANK[g.mode];
        let wins = 0;
        let decided = 0;

        if (g.result === 'victory') {
          wins = n;
          decided = n;
        } else if (g.result === 'defeat') {
          decided = n;
        } else if (g.result === 'rank' && winRank !== undefined && g.rank !== null) {
          decided = n;
          if (g.rank <= winRank) wins = n;
        }
        if (decided === 0) continue;

        const key = keyOf(g);
        add(all, key, wins, decided);
        if (g.brawlerId === brawlerId) add(mine, key, wins, decided);
      }

      return { mine, all };
    }

    /** Shrinks the slice toward its own average before re-centring on 50%. */
    function toSplit(
      mine: Tally,
      all: Tally | undefined,
      parts: { mode: string; mapName: string | null; eventId: number | null },
    ): BrawlerSplit | null {
      if (mine.decided < MIN_SAMPLE_FOR_BRAWLER_SPLIT) return null;
      const average = all && all.decided > 0 ? all.wins / all.decided : 0.5;
      const raw = mine.wins / mine.decided;
      const shrunk =
        (mine.wins + average * PRIOR_BATTLES) / (mine.decided + PRIOR_BATTLES);

      return {
        ...parts,
        winRate: raw,
        score: clampRate(shrunk - average + 0.5),
        decidedSampleSize: mine.decided,
      };
    }

    const byMode = fold(modeGroups, (g) => g.mode);
    const modes: BrawlerSplit[] = [];
    for (const [mode, mine] of byMode.mine) {
      const split = toSplit(mine, byMode.all.get(mode), {
        mode,
        mapName: null,
        eventId: null,
      });
      if (split) modes.push(split);
    }

    const byMap = fold(mapGroups, (g) => `${g.mode}\u0000${g.mapName}`);
    const eventIds = new Map<string, number | null>();
    for (const g of mapGroups) {
      const key = `${g.mode}\u0000${g.mapName}`;
      if (g.eventId !== null && !eventIds.get(key)) eventIds.set(key, g.eventId);
    }

    const maps: BrawlerSplit[] = [];
    for (const [key, mine] of byMap.mine) {
      const [mode, mapName] = key.split('\u0000');
      const split = toSplit(mine, byMap.all.get(key), {
        mode,
        mapName,
        eventId: eventIds.get(key) ?? null,
      });
      if (split) maps.push(split);
    }

    const byScore = (a: BrawlerSplit, b: BrawlerSplit) => b.score - a.score;
    return { modes: modes.sort(byScore), maps: maps.sort(byScore) };
  } catch (error) {
    swallow('compute_getBrawlerSplits', error);
    return empty;
  }
}

/** One point on a brawler's meta-score history. */
export interface BrawlerTrendPoint {
  date: string;
  winRate: number | null;
  /** Baseline-adjusted, so cohort drift does not show up as a trend. */
  normalizedWinRate: number | null;
  usageRate: number | null;
  decidedSampleSize: number;
}

/**
 * A brawler's daily snapshots, oldest first.
 *
 * Read straight from the stored `brawler_stats` rows rather than recomputed:
 * those snapshots are what the tier list showed on each day, so a chart of
 * them is a chart of what the site said, not a retroactive re-scoring.
 */
async function compute_getBrawlerTrend(
  brawlerId: number,
  days = 30,
): Promise<BrawlerTrendPoint[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = new Date(Date.now() - days * 86_400_000);
    const rows = await prisma.brawlerStat.findMany({
      where: { brawlerId, snapshotDate: { gte: since } },
      orderBy: { snapshotDate: 'asc' },
    });

    return rows.map((row) => ({
      date: toIsoDate(row.snapshotDate),
      winRate: row.winRate,
      normalizedWinRate: normalizeWinRate(
        row.winRate,
        row.baselineWinRate,
        row.decidedSampleSize,
      ),
      usageRate: row.usageRate,
      decidedSampleSize: row.decidedSampleSize,
    }));
  } catch (error) {
    swallow('compute_getBrawlerTrend', error);
    return [];
  }
}

/* -------------------------- matchups and synergies ------------------------- */

/**
 * Minimum decided battles behind a single pairing.
 *
 * A matchup splits an already-thin sample by a second brawler, so the floor is
 * what stops the list being a ranking of noise. Pairings below it are dropped
 * entirely rather than shown greyed out: an unreliable counter is worse than
 * no counter, because it will be acted on.
 */
const MIN_SAMPLE_FOR_PAIRING = 20;

export interface BrawlerPairing {
  brawlerId: number;
  winRate: number;
  /** Percentage points above or below this brawler's own overall win rate. */
  edge: number;
  decidedSampleSize: number;
}

export interface BrawlerPairings {
  /** This brawler's win rate across every battle counted here. */
  baseline: number;
  sampleSize: number;
  /** Enemy brawlers, best matchup first. */
  strongAgainst: BrawlerPairing[];
  /** Enemy brawlers, worst matchup first. */
  weakAgainst: BrawlerPairing[];
  /** Team-mates, best synergy first. */
  bestWith: BrawlerPairing[];
}

/**
 * Who this brawler beats, who beats it, and who it wants beside it.
 *
 * Reads `brawler_pair_daily`, the daily roll-up of `battle_team_samples` —
 * so a pairing is counted once, from one side, and never enters the usage or
 * win-rate aggregates that `battle_daily_stats` feeds. The `unnest` that used
 * to expand the id arrays now happens once at roll-up time instead of on every
 * read; this stays raw SQL because the baseline comes from a second table.
 *
 * Every rate is reported as an edge against the brawler's own average in the
 * same sample, not as an absolute. A brawler that wins 58% of everything is
 * not "strong against" the opponent it wins 55% against, and the absolute
 * number would say it was.
 */
/**
 * For each brawler, how far everyone else ends up from their own win rate
 * when facing it (`enemy`) or playing beside it (`ally`), weighted by games.
 * Subtracted from a pairing's edge, it leaves what is specific to the pair.
 */
async function pairingShifts(side: 'enemy' | 'ally', windowDays: number): Promise<Map<number, number>> {
  const [matrix, overall] = await Promise.all([
    cachedPairingMatrix(side, windowDays),
    cachedOverallWinRates(windowDays),
  ]);
  const base = new Map(overall);
  const acc = new Map<number, { excess: number; decided: number }>();
  for (const [brawlerId, otherId, wins, decided] of matrix) {
    const own = base.get(brawlerId);
    if (own === undefined || decided === 0) continue;
    const a = acc.get(otherId) ?? { excess: 0, decided: 0 };
    a.excess += wins - own * decided;
    a.decided += decided;
    acc.set(otherId, a);
  }
  return new Map([...acc].map(([id, a]) => [id, a.decided > 0 ? a.excess / a.decided : 0]));
}

async function compute_getBrawlerPairings(
  brawlerId: number,
  windowDays = 21,
  limit = 5,
): Promise<BrawlerPairings | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const since = windowStartUtc(windowDays);

    const [totals, enemies, allies] = await Promise.all([
      // The brawler's own record, which every edge below is measured against.
      // It cannot be recovered from the pairing roll-up, where one battle
      // contributes several pairs, so it is counted once in its own table.
      prisma.$queryRaw<{ wins: bigint; decided: bigint }[]>`
        SELECT COALESCE(SUM(wins), 0) AS wins, COALESCE(SUM(decided), 0) AS decided
        FROM brawler_team_daily
        WHERE brawler_id = ${brawlerId} AND day >= ${since}
      `,
      // Mirrors are excluded at roll-up time rather than here. A brawler
      // against itself sits at 50% by construction, so for anything with an
      // above-average record the mirror always read as its worst matchup —
      // an artifact of the arithmetic rather than anything about the brawler.
      prisma.$queryRaw<{ other: number; wins: bigint; decided: bigint }[]>`
        SELECT other_brawler_id AS other,
          COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
          SUM(battles) AS decided
        FROM brawler_pair_daily
        WHERE brawler_id = ${brawlerId} AND day >= ${since} AND side = 'enemy'
        GROUP BY other_brawler_id
        HAVING SUM(battles) >= ${MIN_SAMPLE_FOR_PAIRING}
      `,
      prisma.$queryRaw<{ other: number; wins: bigint; decided: bigint }[]>`
        SELECT other_brawler_id AS other,
          COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
          SUM(battles) AS decided
        FROM brawler_pair_daily
        WHERE brawler_id = ${brawlerId} AND day >= ${since} AND side = 'ally'
        GROUP BY other_brawler_id
        HAVING SUM(battles) >= ${MIN_SAMPLE_FOR_PAIRING}
      `,
    ]);

    const sampleSize = Number(totals[0]?.decided ?? 0);
    if (sampleSize < MIN_SAMPLE_FOR_PAIRING) return null;
    const baseline = Number(totals[0]?.wins ?? 0) / sampleSize;

    /*
     * Each edge is measured against what this brawler would be expected to do
     * against (or beside) that particular brawler -- its own rate, moved by
     * how everyone else does against it -- not against its own rate alone.
     * Same correction as the draft helper's (`scorePairings`): until
     * 2026-10-13 a weak opponent made every brawler look like its counter.
     */
    const [enemyShift, allyShift] = await Promise.all([
      pairingShifts('enemy', windowDays),
      pairingShifts('ally', windowDays),
    ]);

    const toPairings = (
      rows: { other: number; wins: bigint; decided: bigint }[],
      shift: Map<number, number>,
    ) =>
      rows
        .map((row) => {
          const decided = Number(row.decided);
          const winRate = Number(row.wins) / decided;
          return {
            brawlerId: row.other,
            winRate,
            edge: winRate - baseline - (shift.get(row.other) ?? 0),
            decidedSampleSize: decided,
          };
        })
        // A pairing that lands on the brawler's own average is not a matchup,
        // it is the absence of one.
        .filter((p) => Math.abs(p.edge) >= 0.02);

    const versus = toPairings(enemies, enemyShift);
    const with_ = toPairings(allies, allyShift);

    /*
     * Split by sign, not by sort order.
     *
     * Taking the best and worst of one list put the same matchup in both
     * columns whenever only one cleared the sample floor: Edgar's only pairing
     * showed as both his strongest and his weakest, at the same negative edge.
     * A favourable matchup is one he wins more than usual, so the sign decides
     * the column and a brawler can only ever appear in one.
     */
    return {
      baseline,
      sampleSize,
      strongAgainst: versus
        .filter((p) => p.edge > 0)
        .sort((a, b) => b.edge - a.edge)
        .slice(0, limit),
      weakAgainst: versus
        .filter((p) => p.edge < 0)
        .sort((a, b) => a.edge - b.edge)
        .slice(0, limit),
      bestWith: [...with_].sort((a, b) => b.edge - a.edge).slice(0, limit),
    };
  } catch (error) {
    swallow('compute_getBrawlerPairings', error);
    return null;
  }
}

/**
 * Battles a trio needs before it says anything.
 *
 * Forty, and the number was argued down to it rather than picked. At twenty,
 * 1,566 trios qualified and the top of every mode sat at 85-90% against a 66%
 * baseline — not a finding, but selection on noise: with thousands of
 * candidates at ~25 battles each, the maximum is extreme by construction.
 * Raising the floor is what makes the top of the list mean something; at forty
 * battles and fifteen distinct players the leaders are comps like one with 550
 * battles across 39 players at 84.5%, which is a real effect.
 *
 * The cost is coverage, and it is steep: 47 Brawl Ball comps survive, 6
 * Knockout, 4 Hot Zone, and nothing at all in five modes. Those modes say so
 * rather than showing a list built from noise.
 *
 * This loosens on its own. The 14-day window still mostly predates the pool
 * going from 1,000 players to 3,000 on 2026-08-30, so roughly a third of the
 * data it could hold is in it. Once the window is entirely post-change the
 * counts should roughly triple without anything here being touched.
 */
const MIN_SAMPLE_FOR_COMP = 40;

/**
 * How many DIFFERENT players must have used a comp before it counts.
 *
 * This is the one that matters, and it is not obvious. A trio of brawlers is a
 * proxy for a trio of *players*: three friends who queue together always bring
 * the same comp, so a strong premade team writes its own win rate into whatever
 * it happens to play. Measured over 14 days of Brawl Ball, win rate was almost
 * a pure function of how many distinct players a comp had:
 *
 *     1 player  -> 87.0%      5 players -> 81.6%
 *     2 players -> 80.9%     10 players -> 69.7%
 *     3 players -> 82.8%     12 players -> 64.0%
 *
 * The mode's own baseline over the same window is ~66%, so at ten distinct
 * players the effect has washed out and above it the numbers are about the
 * comp. Ranking on battles alone would have published a "best comps" page that
 * silently ranked which small groups of strong players exist — every entry at
 * a flat 100%, which is what gave it away.
 *
 * Fifteen rather than ten. Ten flattened the average to the mode baseline,
 * which is what the table above was measuring, but it did not fix the *top* of
 * the list: a comp with fourteen players can still be one player's twenty
 * battles plus thirteen people's one. Paired with the battle floor above,
 * fifteen is where the leaders stop being flukes.
 *
 * A within-player estimator was tried first — each player's rate with the comp
 * minus their own overall rate, which controls for skill exactly. It ranked the
 * same implausible comps at +20 to +30 points, because it does not address the
 * actual problem: selecting a maximum out of thousands of small samples. Sample
 * size was the fix, not a cleverer statistic.
 */
const MIN_DISTINCT_PLAYERS_FOR_COMP = 15;

/**
 * How far back comps read.
 *
 * Straight off the raw team rows rather than a roll-up, because a trio is not
 * a shape any roll-up keeps: `brawler_pair_daily` folds a battle into pairs and
 * `brawler_team_daily` folds it into single brawlers, and neither can be
 * reassembled into "these three, together". A fourth roll-up would mean a
 * migration and a new storage plateau to re-derive, for a query measured at
 * 935ms over 250k rows — which, cached for three hours, runs eight times a day.
 *
 * Bounded by RAW_BATTLE_RETENTION_DAYS in lib/aggregation, which is 14 and
 * deliberate. Under storage pressure the prune shortens that window, and this
 * thins out with it rather than breaking: fewer trios clear the floor, and the
 * page says so instead of inventing them.
 */
const COMP_WINDOW_DAYS = 14;

export interface TeamComp {
  /** Ascending, so the same three brawlers are always the same comp. */
  brawlerIds: number[];
  battles: number;
  /** Distinct players who used it — the sample size that actually matters. */
  players: number;
  winRate: number;
  /** 0.5 is the mode's own average, so a comp is judged against its mode. */
  normalizedWinRate: number | null;
  edge: number;
}

export interface ModeComps {
  mode: string;
  baseline: number;
  sampleSize: number;
  comps: TeamComp[];
}

/**
 * The trios that actually win, per mode.
 *
 * Measured against the mode rather than the roster, because modes do not share
 * a baseline — a comp that wins 54% of Heist matches has done something; the
 * same number in a mode the sample wins 54% of anyway has done nothing. The
 * mode's own rate is subtracted first, and `normalizeWinRate` then shrinks
 * toward it, so a 20-battle comp has to be genuinely better to outrank a
 * 200-battle one.
 *
 * Every mode is computed in one pass and cached together. Splitting it per
 * mode would repeat the same scan nine times for one page.
 *
 * Both Ranked and ladder count. Ladder is the larger half and its teams are
 * matched at random, which — for measuring whether three brawlers work
 * together — is a cleaner experiment than Ranked, where a good drafter picks
 * good comps and the two effects cannot be separated.
 */
/**
 * Every three-brawler team seen in team battles since `since`, one row per
 * team per battle, as a `trio_obs` CTE: mode, map ('' when unknown), the
 * sorted trio, whether it won, and which pool player's log it came from.
 *
 * Since 2026-10-13 the opposing team counts too, in Solo Ranked: those teams
 * are three solo players matched at random, so the other side's trio is as
 * good an observation as the sampled player's own and doubles the sample.
 * Everywhere else only the sampled side counts, because the other side may be
 * a premade that plays together all day and would flood its own trio.
 *
 * A battle seen from several pool players is counted once per trio.
 * `bracket` keeps Ranked lobbies of that rank only (lib/rank-brackets).
 */
function trioObservations(since: Date, types: readonly string[], bracket?: number): Prisma.Sql {
  const rank = bracket
    ? Prisma.sql`AND (CASE WHEN s.lobby_rank <= 12 THEN 1 WHEN s.lobby_rank <= 15 THEN 2
                          WHEN s.lobby_rank <= 18 THEN 3 ELSE 4 END) = ${bracket}`
    : Prisma.empty;
  const join = bracket
    ? Prisma.sql`JOIN battle_samples s ON s.battle_key = t.battle_key AND s.lobby_rank IS NOT NULL`
    : Prisma.empty;
  return Prisma.sql`
    trio_obs AS (
      SELECT DISTINCT ON (o.battle_time, o.map_name, o.trio) o.*
      FROM (
        SELECT t.battle_time, t.mode, COALESCE(t.map_name, '') AS map_name, t.player_tag AS observer,
               (SELECT array_agg(x ORDER BY x) FROM unnest(t.ally_brawler_ids || t.brawler_id) x) AS trio,
               t.result = 'victory' AS won
        FROM battle_team_samples t ${join}
        WHERE t.battle_time >= ${since}
          AND t.battle_type = ANY(${[...types]}::text[])
          AND array_length(t.ally_brawler_ids, 1) = 2
          AND t.result IN ('victory', 'defeat') ${rank}
        UNION ALL
        SELECT t.battle_time, t.mode, COALESCE(t.map_name, ''), t.player_tag,
               (SELECT array_agg(x ORDER BY x) FROM unnest(t.enemy_brawler_ids) x),
               t.result = 'defeat'
        FROM battle_team_samples t ${join}
        WHERE t.battle_time >= ${since}
          AND t.battle_type = 'soloRanked'
          AND t.battle_type = ANY(${[...types]}::text[])
          AND array_length(t.enemy_brawler_ids, 1) = 3
          AND t.result IN ('victory', 'defeat') ${rank}
      ) o
      ORDER BY o.battle_time, o.map_name, o.trio
    )
  `;
}

/** Every battle type that can carry a three-brawler team. */
const TEAM_BATTLE_TYPES = ['ranked', 'soloRanked', 'teamRanked', 'challenge', 'tournament'] as const;

async function compute_getTeamComps(limit = 12): Promise<ModeComps[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(COMP_WINDOW_DAYS);

    const obs = trioObservations(since, TEAM_BATTLE_TYPES);
    const [totals, trios] = await Promise.all([
      prisma.$queryRaw<{ mode: string; wins: bigint; decided: bigint }[]>`
        WITH ${obs}
        SELECT mode,
          COUNT(*) FILTER (WHERE won) AS wins,
          COUNT(*) AS decided
        FROM trio_obs
        GROUP BY mode
      `,
      /*
       * `battle_key` is unique per row, so a battle contributes to a trio once
       * even when several of its players are in the sampled pool — checked,
       * because counting the same win three times would inflate exactly the
       * comps that are most popular among sampled players.
       */
      prisma.$queryRaw<
        { mode: string; trio: number[]; wins: bigint; decided: bigint; players: bigint }[]
      >`
        WITH ${obs}
        SELECT mode, trio,
          COUNT(*) FILTER (WHERE won) AS wins,
          COUNT(*) AS decided,
          COUNT(DISTINCT observer) AS players
        FROM trio_obs
        GROUP BY mode, trio
        HAVING COUNT(*) >= ${MIN_SAMPLE_FOR_COMP}
           AND COUNT(DISTINCT observer) >= ${MIN_DISTINCT_PLAYERS_FOR_COMP}
      `,
    ]);

    return assembleTeamComps(totals, trios, limit);
  } catch (error) {
    swallow('compute_getTeamComps', error);
    return [];
  }
}

type TeamCompTotalRow = { mode: string; wins: bigint; decided: bigint };
type TeamCompTrioRow = { mode: string; trio: number[]; wins: bigint; decided: bigint; players: bigint };

/** Team-comp rows into per-mode lists: shared by the live query and the precompute's single pass. */
function assembleTeamComps(totals: TeamCompTotalRow[], trios: TeamCompTrioRow[], limit: number): ModeComps[] {
  const baselines = new Map(
    totals.map((row) => [
      row.mode,
      {
        baseline: Number(row.decided) > 0 ? Number(row.wins) / Number(row.decided) : 0.5,
        sampleSize: Number(row.decided),
      },
    ]),
  );

  const byMode = new Map<string, TeamComp[]>();
  for (const row of trios) {
    const base = baselines.get(row.mode);
    if (!base) continue;

    const battles = Number(row.decided);
    const winRate = Number(row.wins) / battles;
    const list = byMode.get(row.mode) ?? [];
    list.push({
      brawlerIds: row.trio,
      battles,
      players: Number(row.players),
      winRate,
      normalizedWinRate: normalizeWinRate(winRate, base.baseline, battles),
      edge: winRate - base.baseline,
    });
    byMode.set(row.mode, list);
  }

  return [...byMode.entries()]
    .map(([mode, comps]) => ({
      mode,
      baseline: baselines.get(mode)?.baseline ?? 0.5,
      sampleSize: baselines.get(mode)?.sampleSize ?? 0,
      comps: comps
        .sort((a, b) => (b.normalizedWinRate ?? 0) - (a.normalizedWinRate ?? 0))
        .slice(0, limit),
    }))
    // Most-played mode first: it is the one most readers came for.
    .sort((a, b) => b.sampleSize - a.sampleSize);
}

export interface MapMatchup {
  brawlerId: number;
  againstBrawlerId: number;
  battles: number;
  winRate: number;
  /** Against the same brawler's record on this map, not its record overall. */
  edge: number;
}

/**
 * Which brawlers beat which, on a specific map.
 *
 * The site already answers "who is good on this map" and "who beats this
 * brawler". The gap between them is the question a draft actually asks: they
 * have picked Shelly and we are on Hard Rock Mine, so does Nita beat her *here*
 * — which is not the same as whether Nita beats her on average, because maps
 * decide engagement range and cover far more than the roster does.
 *
 * Measured against the brawler's own record on the same map, so a map that
 * simply favours a brawler does not make every one of its matchups look
 * winning. That is the whole reason the baseline is per-map rather than global.
 *
 * 1,725 map-matchup cells clear 40 battles across 131 maps — around thirteen a
 * map, which is a short honest list rather than a full grid. The grid would be
 * 11,000 cells per map and almost all of them empty.
 *
 * Every map is computed in one pass and cached together, for the same reason
 * comps are: the alternative is one full scan of the raw rows per map page.
 */
/*
 * Returns entries, not a Map.
 *
 * `unstable_cache` serialises what it stores, and a Map does not survive the
 * round trip — it comes back as a plain object, so the first (uncached) call
 * works and every later one throws `c.get is not a function`. That is a
 * genuinely nasty shape of bug: it passes every local test, passes the first
 * request after a deploy, and only breaks once the cache is warm.
 *
 * `getBestPicksByMode` already had the answer: cache the entries and rebuild
 * the Map outside the cache boundary.
 */
async function compute_getMapMatchups(limit = 8): Promise<[string, MapMatchup[]][]> {
  const prisma = getPrisma();
  const out = new Map<string, MapMatchup[]>();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(COMP_WINDOW_DAYS);

    const rows = await prisma.$queryRaw<
      {
        map_name: string;
        a: number;
        b: number;
        wins: bigint;
        decided: bigint;
        base_wins: bigint;
        base_decided: bigint;
      }[]
    >`
      WITH faced AS (
        SELECT map_name, brawler_id AS a, unnest(enemy_brawler_ids) AS b,
          (result = 'victory')::int AS win
        FROM battle_team_samples
        WHERE battle_time >= ${since}
          AND map_name IS NOT NULL
          AND result IN ('victory', 'defeat')
      ),
      base AS (
        SELECT map_name, a, SUM(win) AS wins, COUNT(*) AS decided
        FROM faced GROUP BY map_name, a
      )
      SELECT f.map_name, f.a, f.b,
        SUM(f.win) AS wins, COUNT(*) AS decided,
        MAX(base.wins) AS base_wins, MAX(base.decided) AS base_decided
      FROM faced f
      JOIN base ON base.map_name = f.map_name AND base.a = f.a
      GROUP BY f.map_name, f.a, f.b
      HAVING COUNT(*) >= ${MIN_SAMPLE_FOR_COMP}
    `;

    for (const row of rows) {
      const decided = Number(row.decided);
      const baseDecided = Number(row.base_decided);
      if (decided === 0 || baseDecided === 0) continue;

      const winRate = Number(row.wins) / decided;
      const edge = winRate - Number(row.base_wins) / baseDecided;
      // A matchup that lands on the brawler's own map average is not a matchup.
      if (Math.abs(edge) < 0.05) continue;

      const list = out.get(row.map_name) ?? [];
      list.push({
        brawlerId: row.a,
        againstBrawlerId: row.b,
        battles: decided,
        winRate,
        edge,
      });
      out.set(row.map_name, list);
    }

    /*
     * Balanced by sign rather than ranked by magnitude.
     *
     * Sorting on |edge| alone filled every map with losing matchups — the bad
     * ones are simply more extreme — so the list told a drafter what not to do
     * and never what to do. Taking each end separately guarantees both, and
     * the merge leaves the whole list running best to worst.
     */
    const half = Math.max(1, Math.floor(limit / 2));
    for (const [map, list] of out) {
      const sorted = [...list].sort((x, y) => y.edge - x.edge);
      const best = sorted.slice(0, half);
      const worst = sorted.slice(-half).filter((m) => !best.includes(m));
      out.set(map, [...best, ...worst].sort((x, y) => y.edge - x.edge));
    }

    return [...out];
  } catch (error) {
    swallow('compute_getMapMatchups', error);
    return [...out];
  }
}

export type DiscoveryKind =
  | 'secret-pick'
  | 'meta-trap'
  | 'giant-killer'
  | 'secret-duo'
  | 'map-surprise'
  | 'overnight-rise';

export interface Discovery {
  kind: DiscoveryKind;
  /** One or two brawlers, in reading order: the subject first. */
  brawlerIds: number[];
  brawlerNames: string[];
  /** The number the discovery is about — a win rate, or a delta in points. */
  value: number;
  /** What that number is measured against. */
  comparison: number;
  sampleSize: number;
  /** A map or mode name, where the finding is specific to one. */
  context?: string;
  href: string;
}

/** A pairing needs far more evidence than a comp: it is picked, not drafted. */
const MIN_SAMPLE_FOR_DISCOVERY = 300;

/** Enough that a "nobody plays this" claim is about the roster, not the tail. */
const SECRET_PICK_MAX_USAGE = 0.01;

/**
 * Six findings a reader would not get from a ranked table.
 *
 * The site is full of sorted lists, and a sorted list answers "who is best"
 * while hiding everything interesting: the brawler winning quietly at 0.4%
 * usage, the popular pick that loses, the matchup that is not close. Each of
 * these is a *contrast* — a number against the number it should have been —
 * and a table cannot show a contrast without the reader doing the subtraction.
 *
 * Deterministic, not generated. Every one is the argmax of a stated quantity
 * over a stated population, so the same data always produces the same six, and
 * the page can be regenerated from scratch without drifting.
 *
 * Each returns null rather than a weak entry when nothing clears its floor,
 * and the page renders what it gets. A day with four discoveries shows four.
 */
async function compute_getDailyDiscoveries(): Promise<Discovery[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const [index, movers, mapPicks] = await Promise.all([
      getMetaIndex('ranked', 7).catch(() => new Map<number, ScoredBrawler>()),
      getMetaMovers(1).catch(() => [] as MetaMover[]),
      getRankedMapPicks(6).catch(() => [] as RankedMapPicks[]),
    ]);

    const scored = [...index.values()].filter(
      (b) => b.normalizedWinRate !== null && b.decidedSampleSize >= MIN_SAMPLE_FOR_DISCOVERY,
    );
    const nameOf = (id: number) => index.get(id)?.brawlerName ?? `#${id}`;
    const out: Discovery[] = [];

    /*
     * 1. Winning quietly: the best record among brawlers almost nobody picks —
     *    excluding whatever the tier list is already shouting about.
     *
     * The meta score deliberately rewards a strong record at low usage, so its
     * top entries are often exactly the brawlers this would pick. The first
     * version named Amber, which is true (0.78% usage) and useless: Amber was
     * also rank 1 on the tier list. A secret the front page already tells you
     * is not a secret, so the top of the ranking is off the table.
     */
    const headline = new Set(
      [...scored]
        .sort((a, b) => (b.metaScore ?? 0) - (a.metaScore ?? 0))
        .slice(0, 10)
        .map((b) => b.brawlerId),
    );
    const secret = scored
      .filter((b) => (b.usageRate ?? 1) <= SECRET_PICK_MAX_USAGE && !headline.has(b.brawlerId))
      .sort((a, b) => (b.normalizedWinRate ?? 0) - (a.normalizedWinRate ?? 0))[0];
    if (secret && (secret.normalizedWinRate ?? 0) > 0.52) {
      out.push({
        kind: 'secret-pick',
        brawlerIds: [secret.brawlerId],
        brawlerNames: [secret.brawlerName],
        value: secret.normalizedWinRate ?? 0,
        comparison: secret.usageRate ?? 0,
        sampleSize: secret.decidedSampleSize,
        href: brawlerPath(secret.brawlerId, secret.brawlerName),
      });
    }

    // 2. The inverse: heavily picked and losing. Ranked by usage, not by how
    //    badly it loses — a popular trap is more interesting than a bad one.
    const trap = scored
      .filter((b) => (b.normalizedWinRate ?? 1) < 0.485)
      .sort((a, b) => (b.usageRate ?? 0) - (a.usageRate ?? 0))[0];
    if (trap && (trap.usageRate ?? 0) > 0.02) {
      out.push({
        kind: 'meta-trap',
        brawlerIds: [trap.brawlerId],
        brawlerNames: [trap.brawlerName],
        value: trap.normalizedWinRate ?? 0,
        comparison: trap.usageRate ?? 0,
        sampleSize: trap.decidedSampleSize,
        href: brawlerPath(trap.brawlerId, trap.brawlerName),
      });
    }

    // 3 and 4. The most one-sided matchup, and the best partnership, from the
    //    same roll-up — each measured against the subject's own overall record
    //    so a strong brawler does not simply own both lists.
    const pairSince = windowStartUtc(14);
    const [pairs, pairBaselines] = await Promise.all([
      prisma.$queryRaw<{ side: string; a: number; b: number; wins: bigint; decided: bigint }[]>`
        SELECT side, brawler_id AS a, other_brawler_id AS b,
          COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
          SUM(battles) AS decided
        FROM brawler_pair_daily
        WHERE day >= ${pairSince}
        GROUP BY side, brawler_id, other_brawler_id
        HAVING SUM(battles) >= ${MIN_SAMPLE_FOR_DISCOVERY}
      `,
      /*
       * The baseline has to come from the same place over the same window.
       *
       * The first version measured these pairings against the brawler's Ranked
       * form from `getMetaIndex` — a different format over a different number
       * of days, since `brawler_pair_daily` is rolled up from every battle type
       * and read here over fourteen. Every edge came out inflated, and
       * plausibly so: +30 points looks like a discovery rather than a units
       * mismatch. `brawler_team_daily` is the same roll-up of the same battles,
       * which is why getBrawlerPairings uses it too.
       */
      prisma.$queryRaw<{ id: number; wins: bigint; decided: bigint }[]>`
        SELECT brawler_id AS id, SUM(wins) AS wins, SUM(decided) AS decided
        FROM brawler_team_daily
        WHERE day >= ${pairSince}
        GROUP BY brawler_id
      `,
    ]);

    const baselineFor = new Map(
      pairBaselines
        .filter((row) => Number(row.decided) > 0)
        .map((row) => [row.id, Number(row.wins) / Number(row.decided)]),
    );

    const edgeOf = (row: { a: number; wins: bigint; decided: bigint }) => {
      const own = baselineFor.get(row.a);
      if (own === undefined) return null;
      return Number(row.wins) / Number(row.decided) - own;
    };

    const best = (side: string, kind: DiscoveryKind) => {
      let top: { row: (typeof pairs)[number]; edge: number } | null = null;
      for (const row of pairs) {
        if (row.side !== side) continue;
        const edge = edgeOf(row);
        if (edge === null) continue;
        if (!top || edge > top.edge) top = { row, edge };
      }
      if (!top || top.edge < 0.05) return;
      out.push({
        kind,
        brawlerIds: [top.row.a, top.row.b],
        brawlerNames: [nameOf(top.row.a), nameOf(top.row.b)],
        value: Number(top.row.wins) / Number(top.row.decided),
        comparison: baselineFor.get(top.row.a) ?? 0.5,
        sampleSize: Number(top.row.decided),
        href: brawlerPath(top.row.a, nameOf(top.row.a)),
      });
    };
    best('enemy', 'giant-killer');
    best('ally', 'secret-duo');

    // 5. A brawler that behaves differently on one map than it does anywhere
    //    else — the largest gap between its map score and its overall form.
    let surprise: { pick: RankedMapPick; map: RankedMapPicks; edge: number } | null = null;
    for (const map of mapPicks) {
      for (const pick of map.picks) {
        const edge = pick.score - pick.overallScore;
        if (pick.decidedSampleSize < 60) continue;
        if (!surprise || edge > surprise.edge) surprise = { pick, map, edge };
      }
    }
    if (surprise && surprise.edge > 0.03) {
      out.push({
        kind: 'map-surprise',
        brawlerIds: [surprise.pick.brawlerId],
        brawlerNames: [surprise.pick.brawlerName],
        value: surprise.pick.score,
        comparison: surprise.pick.overallScore,
        sampleSize: surprise.pick.decidedSampleSize,
        context: surprise.map.mapName,
        href: `/maps/${slugify(surprise.map.mode)}/${slugify(surprise.map.mapName)}`,
      });
    }

    // 6. Yesterday against today, on the same score the tier list ranks.
    const risen = movers
      .filter((m) => m.sampleSize >= MIN_SAMPLE_FOR_DISCOVERY)
      .sort((a, b) => b.metaScoreDelta - a.metaScoreDelta)[0];
    if (risen && risen.metaScoreDelta > 0.2) {
      out.push({
        kind: 'overnight-rise',
        brawlerIds: [risen.brawlerId],
        brawlerNames: [risen.brawlerName],
        value: risen.metaScoreNow,
        comparison: risen.metaScoreBefore,
        sampleSize: risen.sampleSize,
        href: brawlerPath(risen.brawlerId, risen.brawlerName),
      });
    }

    return out;
  } catch (error) {
    swallow('compute_getDailyDiscoveries', error);
    return [];
  }
}


/** How a brawler does against a specific set of opponents. */
export interface CounterScore {
  brawlerId: number;
  /**
   * Win rate across the named opponents, weighted by how often each was faced.
   *
   * Previously "the rate in battles where at least one of them was present",
   * counting such a battle once. The pairing roll-up counts per pairing, so a
   * battle against two of the named opponents now contributes twice — once per
   * matchup. That makes this a per-matchup average rather than a per-battle
   * one, which is the more useful reading for a draft anyway: facing two of
   * the enemy's picks is two matchups, and weighting it as one understated it.
   */
  winRate: number;
  /** That rate minus the brawler's own overall rate in the same window. */
  edge: number;
  decidedSampleSize: number;
}

/**
 * Every brawler's record against a given enemy line-up, in two queries.
 *
 * The draft helper needs this for the whole roster at once, which is why it is
 * one grouped query over an array overlap rather than a head-to-head lookup per
 * candidate — that would be a hundred round trips per draft.
 *
 * Reported as an edge against the brawler's own overall rate, so a brawler that
 * simply wins a lot does not appear to counter everything.
 */
export function getCounterScores(
  enemyIds: number[],
  windowDays = 21,
  /** A Ranked bracket (lib/rank-brackets): that rank's lobbies only. */
  bracket?: number,
): Promise<Map<number, CounterScore>> {
  return pairingScores(enemyIds, 'enemy', windowDays, bracket);
}

/**
 * The same measurement from the other side: how a brawler does *alongside* a
 * given line-up rather than against it.
 *
 * A Ranked draft alternates picks, so by the time you choose you usually know
 * some of your own team as well as some of theirs — and the two questions have
 * different answers. A brawler can counter the enemy's comp and still be a poor
 * fit beside your own. The roll-up already stores both sides (`side = 'ally'`
 * comes from `allyBrawlerIds`), so this costs nothing new to collect.
 *
 * Same edge semantics: the rate alongside those brawlers minus the brawler's
 * own overall rate, so a brawler that simply wins a lot does not appear to
 * synergise with everything.
 */
export function getAllyScores(
  allyIds: number[],
  windowDays = 21,
  bracket?: number,
): Promise<Map<number, CounterScore>> {
  return pairingScores(allyIds, 'ally', windowDays, bracket);
}

/**
 * One brawler's record against one named opponent, summed over the window.
 *
 * A flat tuple rather than an object because there are ~11,300 of these per
 * side and this is what gets serialised into the cache. Field names would
 * roughly triple it for no benefit — nothing reads these except the loop below.
 */
type PairingRow = [brawlerId: number, otherId: number, wins: number, decided: number];

/**
 * Every pairing on one side of the ball, for the whole roster at once.
 *
 * The lineup-shaped query this replaces was the most expensive thing on the
 * site, and the reason is worth stating because it is not obvious from reading
 * it: `getCounterScores(enemies)` looks like it needs the database because its
 * *answer* depends on which enemies were named. But the **data** it reads does
 * not. `brawler_pair_daily` is a fixed ~90x90x2 matrix, and naming a lineup
 * only picks which cells to add up — which is arithmetic, not a query.
 *
 * So the matrix is fetched once every `READ_CACHE_SECONDS` and every draft
 * state is summed out of it in memory. That matters far more than the usual
 * cache saving, because `/draft` renders per request over a state space of
 * ~3x10^11 URLs (AGENTS.md trap 5): there is no cache key that a crawler
 * walking it will ever hit twice, so caching *per lineup* would buy nothing and
 * would write an unbounded number of entries to a disk that has already filled
 * once. Caching the matrix instead has a key space of two.
 *
 * Measured on 2026-09-11, during the outage this was written for: `/draft`
 * renders had a median of 11.1s and a p95 of 74s, with Postgres backends
 * pegged, because every one of 58 requests a second ran two 21-day aggregations
 * over the largest roll-up in the database.
 */
async function compute_pairingMatrix(
  side: 'enemy' | 'ally',
  windowDays: number,
): Promise<PairingRow[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  const since = windowStartUtc(windowDays);
  // Grouped by the pair rather than by the subject, which is the whole trick:
  // the old query collapsed `other_brawler_id` inside the database because it
  // had already filtered to one lineup. Keeping that column is what makes one
  // result serve every lineup.
  const rows = await prisma.$queryRaw<
    { brawler_id: number; other_brawler_id: number; wins: bigint; decided: bigint }[]
  >`
    SELECT brawler_id, other_brawler_id,
      COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
      SUM(battles) AS decided
    FROM brawler_pair_daily
    WHERE day >= ${since}
      AND side = ${side}
    GROUP BY brawler_id, other_brawler_id
  `;

  // Numbers, not bigints: `unstable_cache` serialises through JSON and
  // JSON.stringify throws outright on a BigInt. That failure is invisible
  // locally, because the first uncached call never serialises anything.
  return rows.map((r) => [
    r.brawler_id,
    r.other_brawler_id,
    Number(r.wins),
    Number(r.decided),
  ]);
}

/**
 * Each brawler's own win rate over the window, which every edge is measured
 * against.
 *
 * Split out and cached separately because it never depended on the lineup at
 * all — the same roster-wide aggregate was being recomputed on every draft
 * render, and *twice* per render, since counters and synergies each asked for
 * it. Entries rather than a Map: see `compute_getMapMatchups`.
 */
async function compute_overallWinRates(windowDays: number): Promise<[number, number][]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  const since = windowStartUtc(windowDays);
  const rows = await prisma.$queryRaw<{ brawler_id: number; wins: bigint; decided: bigint }[]>`
    SELECT brawler_id,
      COALESCE(SUM(wins), 0) AS wins,
      COALESCE(SUM(decided), 0) AS decided
    FROM brawler_team_daily
    WHERE day >= ${since}
    GROUP BY brawler_id
  `;

  // Brawlers with nothing decided are dropped rather than stored as null: the
  // consumer skips them either way, and an absent key says so more cheaply.
  return rows.flatMap((r) =>
    Number(r.decided) > 0
      ? [[r.brawler_id, Number(r.wins) / Number(r.decided)] as [number, number]]
      : [],
  );
}

/**
 * Sums the named brawlers' columns of a matrix into edges.
 *
 * Measured against what the brawler would be expected to do against (or
 * beside) those particular brawlers, not just against its own usual rate.
 * Until 2026-10-13 the expectation was the brawler's own rate alone, which
 * left the opponent's strength in every edge: against Shelly -- the starter
 * brawler, often in weaker hands -- nearly every brawler showed +27 points
 * and an 80-88% win rate, as if all of them countered her. So the expected
 * rate against opponent O is the brawler's own rate plus how far everyone
 * else ends up from their own rates against O (the mean edge into O,
 * weighted by games). An edge is then what is specific to this pairing.
 * The order of candidates for one lineup barely moves; the numbers become
 * ones a reader can believe.
 */
function scorePairings(
  matrix: PairingRow[],
  overall: [number, number][],
  otherIds: number[],
): Map<number, CounterScore> {
  const out = new Map<number, CounterScore>();
  const named = new Set(otherIds);
  const base = new Map(overall);

  // How everyone does against each named brawler, beyond their own rates.
  const into = new Map<number, { excess: number; decided: number }>();
  for (const [brawlerId, otherId, wins, decided] of matrix) {
    if (!named.has(otherId)) continue;
    const own = base.get(brawlerId);
    if (own === undefined || decided === 0) continue;
    const acc = into.get(otherId) ?? { excess: 0, decided: 0 };
    acc.excess += wins - own * decided;
    acc.decided += decided;
    into.set(otherId, acc);
  }
  const shift = (otherId: number) => {
    const acc = into.get(otherId);
    return acc && acc.decided > 0 ? acc.excess / acc.decided : 0;
  };

  const totals = new Map<number, { wins: number; decided: number; expected: number }>();
  for (const [brawlerId, otherId, wins, decided] of matrix) {
    if (!named.has(otherId)) continue;
    const own = base.get(brawlerId);
    if (own === undefined) continue;
    const running = totals.get(brawlerId) ?? { wins: 0, decided: 0, expected: 0 };
    running.wins += wins;
    running.decided += decided;
    running.expected += decided * (own + shift(otherId));
    totals.set(brawlerId, running);
  }

  for (const [brawlerId, total] of totals) {
    // The old query's HAVING, which applied to the total across the named
    // opponents rather than to any single pairing. Same here.
    if (total.decided < MIN_SAMPLE_FOR_PAIRING) continue;
    const winRate = total.wins / total.decided;
    out.set(brawlerId, {
      brawlerId,
      winRate,
      edge: winRate - total.expected / total.decided,
      decidedSampleSize: total.decided,
    });
  }
  return out;
}

/**
 * The matrices loaded once and read for as many line-ups as the caller likes.
 *
 * The coach (lib/coach, 2026-12-10) tries every brawler a player owns in a
 * finished draft, which is a line-up per brawler. Asking `getCounterScores`
 * each time would read both matrices back out of the cache each time; this
 * reads them once, filed by the named brawler, so a line-up costs a few
 * hundred additions.
 */
export async function getPairingReader(
  side: 'enemy' | 'ally',
  windowDays = 21,
  bracket?: number,
): Promise<(otherIds: number[]) => Map<number, CounterScore>> {
  const byOther = (matrix: PairingRow[]) => {
    const out = new Map<number, PairingRow[]>();
    for (const row of matrix) {
      const rows = out.get(row[1]);
      if (rows) rows.push(row);
      else out.set(row[1], [row]);
    }
    return (ids: number[]) => [...new Set(ids)].flatMap((id) => out.get(id) ?? []);
  };
  const [matrix, overall] = await Promise.all([
    cachedPairingMatrix(side, windowDays),
    cachedOverallWinRates(windowDays),
  ]);
  const all = byOther(matrix);
  if (!bracket) return (otherIds) => scorePairings(all(otherIds), overall, otherIds);

  /*
   * At one rank: that rank's Ranked lobbies, measured against the brawler's
   * own rate at that rank. A brawler with too few battles against the named
   * line-up at this rank keeps its every-rank answer rather than vanishing
   * from the draft -- the enemy can still pick it.
   */
  const [rankMatrix, rankOverall] = await Promise.all([
    cachedRankedPairingMatrix(side, windowDays, bracket),
    cachedRankedOverallWinRates(windowDays, bracket),
  ]);
  const ranked = byOther(rankMatrix);
  return (otherIds) => {
    const atRank = scorePairings(ranked(otherIds), rankOverall, otherIds);
    for (const [id, score] of scorePairings(all(otherIds), overall, otherIds)) if (!atRank.has(id)) atRank.set(id, score);
    return atRank;
  };
}

async function pairingScores(
  otherIds: number[],
  side: 'enemy' | 'ally',
  windowDays: number,
  bracket?: number,
): Promise<Map<number, CounterScore>> {
  if (otherIds.length === 0) return new Map();

  try {
    return (await getPairingReader(side, windowDays, bracket))(otherIds);
  } catch (error) {
    swallow('pairingScores', error);
    return new Map();
  }
}

/** `compute_pairingMatrix` for one Ranked bracket, from `ranked_pair_daily`. */
/**
 * Safe first picks for one map (2026-11-06): strong here and hard to punish.
 *
 * A first pick is made before the enemy has shown anything, so the question
 * is not "who beats their team" but "how good is their best answer to me".
 * The answer is taken from the map's strongest picks, because those are what
 * a sensible enemy counter-picks with here: for each candidate, its worst
 * matchup among them. Safety is the candidate's map score plus that worst
 * edge, so a brawler that is strong but has one brutal answer on this map
 * drops below one that is slightly weaker and has none.
 *
 * Each edge is shrunk toward zero by its sample before the worst is chosen:
 * the minimum of ten noisy numbers is mostly noise otherwise, and a
 * thinly-measured "hard counter" would decide the list. Candidates with too
 * few measured matchups are left out rather than looking safe for want of
 * evidence. Everything comes from the cached pairing matrices, so this adds
 * in-memory passes, not queries.
 */
export interface SafePick {
  brawlerId: number;
  brawlerName: string;
  mapScore: number;
  safety: number;
  worst: { brawlerId: number; brawlerName: string; edge: number } | null;
}

const SAFE_CANDIDATES = 20;
const SAFE_THREATS = 10;
const SAFE_MIN_MAP_BATTLES = 30;
const SAFE_MIN_THREATS_MEASURED = 4;
const SAFE_EDGE_SHRINK = 60;
const SAFE_RETURN = 3;

export async function getSafePicks(
  picks: { brawlerId: number; brawlerName: string; score: number; decidedSampleSize: number }[],
  bracket?: number,
  windowDays = 21,
): Promise<SafePick[]> {
  const solid = picks
    .filter((p) => p.decidedSampleSize >= SAFE_MIN_MAP_BATTLES)
    .sort((a, b) => b.score - a.score);
  if (solid.length < 2) return [];
  const threats = solid.slice(0, SAFE_THREATS);
  const against = await Promise.all(
    threats.map(async (threat) => [threat, await pairingScores([threat.brawlerId], 'enemy', windowDays, bracket)] as const),
  );
  const out: SafePick[] = [];
  for (const candidate of solid.slice(0, SAFE_CANDIDATES)) {
    let worst: SafePick['worst'] = null;
    let measured = 0;
    for (const [threat, scores] of against) {
      if (threat.brawlerId === candidate.brawlerId) continue;
      const score = scores.get(candidate.brawlerId);
      if (!score) continue;
      measured += 1;
      const edge = (score.edge * score.decidedSampleSize) / (score.decidedSampleSize + SAFE_EDGE_SHRINK);
      if (!worst || edge < worst.edge) worst = { brawlerId: threat.brawlerId, brawlerName: threat.brawlerName, edge };
    }
    if (measured < SAFE_MIN_THREATS_MEASURED) continue;
    out.push({
      brawlerId: candidate.brawlerId,
      brawlerName: candidate.brawlerName,
      mapScore: candidate.score,
      safety: candidate.score + Math.min(0, worst?.edge ?? 0),
      worst,
    });
  }
  return out.sort((a, b) => b.safety - a.safety).slice(0, SAFE_RETURN);
}

async function compute_rankedPairingMatrix(
  side: 'enemy' | 'ally',
  windowDays: number,
  /** Omitted: every rank, Ranked battles only. */
  bracket?: number,
): Promise<PairingRow[]> {
  const prisma = getPrisma();
  if (!prisma) return [];
  const rows = await prisma.rankedPairDaily.groupBy({
    by: ['brawlerId', 'otherBrawlerId'],
    where: { day: { gte: windowStartUtc(windowDays) }, side, ...(bracket ? { rankBracket: bracket } : {}) },
    _sum: { wins: true, decided: true },
  });
  return rows.map((r) => [r.brawlerId, r.otherBrawlerId, r._sum.wins ?? 0, r._sum.decided ?? 0]);
}

/**
 * Each brawler's own rate at one rank: the baseline its edges there are
 * measured against. From `ranked_lineup_daily`, which is built from the same
 * de-duplicated Ranked battles as `ranked_pair_daily`.
 */
async function compute_rankedOverallWinRates(
  windowDays: number,
  bracket?: number,
): Promise<[number, number][]> {
  const prisma = getPrisma();
  if (!prisma) return [];
  const rows = await prisma.rankedLineupDaily.groupBy({
    by: ['brawlerId'],
    where: {
      day: { gte: windowStartUtc(windowDays) },
      // Every rank's lobbies whose rank is known, the same battles the
      // per-rank matchups are built from.
      rankBracket: bracket ? bracket : { gt: 0 },
    },
    _sum: { wins: true, losses: true },
  });
  return rows.flatMap((r) => {
    const wins = r._sum.wins ?? 0;
    const decided = wins + (r._sum.losses ?? 0);
    return decided > 0 ? [[r.brawlerId, wins / decided] as [number, number]] : [];
  });
}

const cachedRankedPairingMatrix = cachedRead('ranked-pairing-matrix', compute_rankedPairingMatrix);

/**
 * Ranked-only matchups against one or more brawlers, every rank: what the
 * daily "how to beat" post reads. The ladder's matchups carry who plays a
 * brawler as much as the brawler -- the starter brawler is half new players --
 * and a post about Ranked should not.
 */
export async function getRankedCounterScores(
  enemyIds: number[],
  windowDays = 21,
  /** One rank's lobbies only; omitted, every rank. */
  bracket?: number,
): Promise<Map<number, CounterScore>> {
  if (enemyIds.length === 0) return new Map();
  try {
    const [matrix, overall] = await Promise.all([
      cachedRankedPairingMatrix('enemy', windowDays, bracket),
      cachedRankedOverallWinRates(windowDays, bracket),
    ]);
    return scorePairings(matrix, overall, enemyIds);
  } catch (error) {
    swallow('getRankedCounterScores', error);
    return new Map();
  }
}
const cachedRankedOverallWinRates = cachedRead('ranked-overall-win-rates', compute_rankedOverallWinRates);

/** One brawler's record against one specific other brawler. */
export interface HeadToHead {
  winRate: number;
  decidedSampleSize: number;
}

/**
 * How brawler A does with brawler B on the other team.
 *
 * Separate from `getBrawlerPairings` because that one only publishes pairings
 * far enough from the brawler's own average to be worth calling a matchup. A
 * comparison page asks about one specific pair, and "these two are even" is a
 * real answer there.
 */
export async function getHeadToHead(
  brawlerId: number,
  opponentId: number,
  windowDays = 21,
): Promise<HeadToHead | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const since = windowStartUtc(windowDays);
    const rows = await prisma.$queryRaw<{ wins: bigint; decided: bigint }[]>`
      SELECT
        COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
        COALESCE(SUM(battles), 0) AS decided
      FROM brawler_pair_daily
      WHERE brawler_id = ${brawlerId}
        AND day >= ${since}
        AND side = 'enemy'
        AND other_brawler_id = ${opponentId}
    `;

    const decided = Number(rows[0]?.decided ?? 0);
    if (decided < MIN_SAMPLE_FOR_PAIRING) return null;
    return { winRate: Number(rows[0]?.wins ?? 0) / decided, decidedSampleSize: decided };
  } catch (error) {
    swallow('getHeadToHead', error);
    return null;
  }
}

/**
 * Minimum decided battles a brawler needs *on this map* before it can be
 * listed.
 *
 * This is an eligibility gate, not a confidence gate. Its only job is to keep
 * the list drawn from brawlers actually played here rather than from the
 * roster at large; the estimate itself is what handles thin evidence, by
 * shrinking toward the brawler's overall ranked form (see below).
 *
 * It was 8, set when the sample was a third of today's and 12 would have
 * emptied half the maps. At the current rate that let Hank take third on
 * Belle's Rock off 17 battles and Clancy fourth off 9 — shrinkage kept the
 * *number* honest but not the *ordering*, and a reader sees the ordering.
 *
 * 50, re-measured 2026-09-21 over the 21-day window: every map in the current
 * Ranked pool fields between 48 and 73 eligible brawlers at 50 (Safe Zone and
 * Hot Potato the thinnest), and the two maps that just entered the pool still
 * field 34. A map out of rotation for weeks will list fewer, which is the
 * honest reading of it. Re-measure with the same query if the sampling rate
 * changes:
 *
 *   SELECT mode, map_name, count(*) FILTER (WHERE decided >= 50)
 *   FROM (SELECT mode, map_name, brawler_id,
 *           SUM(battles) FILTER (WHERE result IN ('victory','defeat')) AS decided
 *         FROM battle_daily_stats
 *         WHERE day >= CURRENT_DATE - 21 AND map_name IS NOT NULL
 *           AND battle_type IN ('soloRanked','teamRanked')
 *         GROUP BY 1,2,3) per
 *   GROUP BY 1,2;
 */
const MIN_SAMPLE_FOR_MAP_PICK = 150;

/*
 * 50 -> 150 games, and MAP_PRIOR_BATTLES 25 -> 75, on 2026-10-13, when the map
 * picks moved to whole lineups (six appearances per battle). Each appearance
 * is still one game for that brawler, so the old floors meant what they said
 * -- but they had been set for a sixth of the data, and a brawler on 58 games
 * was topping maps with 20,000 battles behind them. The deeper sample can
 * afford to ask for more.
 */

/** Maps needing at least this many decided battles to appear at all. */
const MIN_SAMPLE_FOR_MAP = 20;

/**
 * How far back the per-map ranking looks.
 *
 * Longer than the tier lists' seven days, and deliberately so: a map ranking is
 * the most thinly-evidenced number on the site — competitive Ranked is under a
 * fifth of what gets sampled, and that fifth is then split across ~27 maps and
 * the whole roster. Widening the window is the one lever that thickens it
 * without another API call, and the Ranked map rotation barely moves inside
 * three weeks, so the extra days describe the same maps rather than stale ones.
 *
 * Bounded by ROLLUP_RETENTION_DAYS (30) in `lib/aggregation`, which is what
 * actually limits how far this can go. The raw battles are gone long before
 * that; what this window reads is `battle_daily_stats`.
 */
export const RANKED_MAP_WINDOW_DAYS = 21;

/**
 * How recently a map must have been played to count as in rotation.
 *
 * The window above is three weeks, but the Ranked map pool is set per season
 * and does change — so a window that deep can outlive a rotation and leave
 * retired maps sitting on the board with numbers nobody can act on. This is
 * the guard: depth of evidence from the full window, membership from the last
 * few days only.
 *
 * Four days rather than one, because it has to survive a quiet sampling day.
 * The pool is only sampled a few hundred players at a time and a map with a
 * thin slot can genuinely go a day without appearing; dropping it for that
 * would flicker the board.
 */
export const MAP_ROTATION_GRACE_DAYS = 4;

/**
 * Strength of the map-level prior, in pseudo-battles.
 *
 * Deliberately large relative to the four-to-nine battles a brawler actually
 * has on one map: at n=5 roughly five sixths of the estimate is still the
 * brawler's overall form, which is the correct weighting when five battles is
 * all the evidence there is. As a map fills in, its own record takes over.
 */
const MAP_PRIOR_BATTLES = 75;

/** Decided battles at which a map's own ranking starts carrying real weight. */
const MAP_CONFIDENCE_MEDIUM = 60;
const MAP_CONFIDENCE_HIGH = 150;

function mapConfidence(decided: number): MapConfidence {
  if (decided >= MAP_CONFIDENCE_HIGH) return 'high';
  if (decided >= MAP_CONFIDENCE_MEDIUM) return 'medium';
  return 'low';
}

/**
 * Brawler id and name for every brawler with battles since `since`.
 *
 * Was `battleDailyStat.findMany({ distinct: ['brawlerId'] })` in three
 * places, and Prisma does `distinct` in memory: it fetched every daily row in
 * the window (369,446 for 14 days on 2026-11-05) to keep 108 names, 1-2.5 s a
 * call, and the precompute makes ~40 of those calls a run. GROUP BY returns
 * the 108 rows from the database, and names barely change, so each process
 * keeps them for ten minutes.
 */
const BRAWLER_NAMES_TTL_MS = 10 * 60_000;
const brawlerNamesMemo = new Map<string, { at: number; names: Promise<{ brawlerId: number; brawlerName: string }[]> }>();

function brawlerNamesSince(
  prisma: NonNullable<ReturnType<typeof getPrisma>>,
  since: Date,
): Promise<{ brawlerId: number; brawlerName: string }[]> {
  const key = since.toISOString();
  const hit = brawlerNamesMemo.get(key);
  if (hit && Date.now() - hit.at < BRAWLER_NAMES_TTL_MS) return hit.names;
  const names = prisma.battleDailyStat
    .groupBy({ by: ['brawlerId', 'brawlerName'], where: { day: { gte: since } } })
    .then((rows) => rows.map((r) => ({ brawlerId: r.brawlerId, brawlerName: r.brawlerName })));
  // A failed read is not kept: the next caller asks again.
  names.catch(() => brawlerNamesMemo.delete(key));
  brawlerNamesMemo.set(key, { at: Date.now(), names });
  return names;
}

/**
 * Best brawlers per map, from competitive (Ranked) battles only.
 *
 * Map is recorded per battle sample, so this can only see battles collected
 * after that column was added. Rows without a map are excluded rather than
 * bucketed into an "unknown map", which would quietly poison every ranking.
 *
 * Two things make a per-map ranking different from the per-mode one, and both
 * were getting it wrong before:
 *
 * 1. **The baseline is sample-wide, not per-map.** Ranked matchmaking is
 *    symmetric, so the true average win rate is the same on every map — any
 *    difference between maps is our sampling, not the map. Measured over the
 *    current window the per-map figures ranged from 27% to 71% on forty-odd
 *    battles each, while the sample as a whole sat at 53.6% over 5,231. Scoring
 *    against the per-map number meant subtracting noise: on a map whose sample
 *    happened to read 27%, a brawler losing two games in three cleared the bar
 *    and was published as the map's best pick. Every map is now scored against
 *    the one sample-wide baseline.
 *
 * 2. **The prior is the brawler, not the population.** Splitting by map leaves
 *    each brawler four to nine decided battles. Shrinking that toward the
 *    population mean throws away the most informative thing we know — how the
 *    brawler performs in Ranked generally — and leaves the ordering to
 *    whichever coin flips landed. So the estimate is hierarchical: the
 *    brawler's overall ranked record is itself shrunk toward the sample
 *    baseline, and the map's handful of battles are then shrunk toward *that*.
 *    A brawler needs to beat its own form on this map to rise above itself.
 *
 * A pick is only published if it comes out above the baseline. Ranking within
 * a thin list is one thing; presenting a below-average brawler as a "best
 * pick" is simply wrong, and is what the empty state exists for.
 */
async function computeRankedMapPicks(
  perMap = 3,
  windowDays = RANKED_MAP_WINDOW_DAYS,
  /**
   * Narrows the map half of the query to one map, for its own page. The
   * per-brawler prior is deliberately left unfiltered: it is the brawler's
   * form across all of Ranked, which is exactly what a single map's handful of
   * battles has to be weighed against.
   */
  only?: { mapName: string; mode?: string },
): Promise<RankedMapPicks[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(windowDays);
    const competitive = {
      day: { gte: since },
      battleType: { in: [...COMPETITIVE_BATTLE_TYPES] },
    };

    // Two groupings, one round trip. The first is every ranked battle in the
    // window regardless of map — it is what the per-brawler prior is built
    // from, and it deliberately includes rows sampled before map recording
    // started, since a prior wants all the evidence it can get.
    /*
     * From whole lineups since 2026-10-13 (`ranked_lineup_daily`): every
     * brawler in every sampled Ranked battle rather than the sampled player's
     * own, about six times the evidence per map. Reshaped into the groups the
     * rest of this function always read, so the scoring is untouched. Event
     * ids, for the map artwork, still come from the sampled roll-up.
     */
    const [lineupOverall, lineupMaps, eventRows, names] = await Promise.all([
      prisma.rankedLineupDaily.groupBy({
        by: ['brawlerId'],
        where: { day: { gte: since } },
        _sum: { wins: true, losses: true },
      }),
      prisma.rankedLineupDaily.groupBy({
        by: ['mapName', 'mode', 'brawlerId'],
        where: {
          day: { gte: since },
          mapName: only ? only.mapName : { not: '' },
          ...(only?.mode ? { mode: only.mode } : {}),
        },
        _sum: { wins: true, losses: true },
        // Newest battle per group, folded up per map below: this is what says
        // whether the map is still in the rotation or just still in the window.
        _max: { lastBattleTime: true },
      }),
      prisma.battleDailyStat.groupBy({
        by: ['mapName', 'eventId'],
        where: { ...competitive, mapName: only ? only.mapName : { not: null }, eventId: { not: null } },
      }),
      brawlerNamesSince(prisma, since),
    ]);
    const eventOf = new Map(eventRows.map((r) => [r.mapName, r.eventId]));
    const nameOf = new Map(names.map((n) => [n.brawlerId, n.brawlerName]));
    const overallGroups = lineupOverall.flatMap((g) => [
      { brawlerId: g.brawlerId, result: 'victory', _sum: { battles: g._sum.wins ?? 0 } },
      { brawlerId: g.brawlerId, result: 'defeat', _sum: { battles: g._sum.losses ?? 0 } },
    ]);
    const mapGroups = lineupMaps.flatMap((g) => {
      const base = {
        mapName: g.mapName as string | null,
        eventId: eventOf.get(g.mapName) ?? null,
        mode: g.mode,
        brawlerId: g.brawlerId,
        brawlerName: nameOf.get(g.brawlerId) ?? `Brawler ${g.brawlerId}`,
        _max: g._max,
      };
      return [
        { ...base, result: 'victory', _sum: { battles: g._sum.wins ?? 0 } },
        { ...base, result: 'defeat', _sum: { battles: g._sum.losses ?? 0 } },
      ];
    });

    // Ranked is 3v3 only, so `result` is always victory/defeat/draw here and
    // the showdown placement handling the per-mode picks need does not apply.
    let sampleWins = 0;
    let sampleDecided = 0;
    const overall = new Map<number, { wins: number; decided: number }>();

    for (const g of overallGroups) {
      if (g.result !== 'victory' && g.result !== 'defeat') continue;
      const n = g._sum.battles ?? 0;
      const acc = overall.get(g.brawlerId) ?? { wins: 0, decided: 0 };
      acc.decided += n;
      sampleDecided += n;
      if (g.result === 'victory') {
        acc.wins += n;
        sampleWins += n;
      }
      overall.set(g.brawlerId, acc);
    }

    if (sampleDecided === 0) return [];
    const baseline = sampleWins / sampleDecided;
    const rotationCutoff = Date.now() - MAP_ROTATION_GRACE_DAYS * 86_400_000;

    /** The brawler's overall ranked form, shrunk toward the sample baseline. */
    function priorFor(brawlerId: number): { rate: number; decided: number } {
      const acc = overall.get(brawlerId);
      if (!acc || acc.decided === 0) return { rate: baseline, decided: 0 };
      return {
        rate:
          (acc.wins + baseline * PRIOR_BATTLES) / (acc.decided + PRIOR_BATTLES),
        decided: acc.decided,
      };
    }

    type Acc = { name: string; wins: number; decided: number; total: number };
    type MapAcc = {
      mapName: string;
      eventId: number | null;
      mode: string;
      /** Newest sampled battle on this map, for the rotation check. */
      lastSeen: number;
      brawlers: Map<number, Acc>;
    };
    const byMap = new Map<string, MapAcc>();

    for (const g of mapGroups) {
      if (!g.mapName) continue;
      const key = `${g.mapName}::${g.mode}`;
      const entry =
        byMap.get(key) ??
        {
          mapName: g.mapName,
          eventId: g.eventId,
          mode: g.mode,
          lastSeen: 0,
          brawlers: new Map<number, Acc>(),
        };
      const seen = g._max.lastBattleTime?.getTime() ?? 0;
      if (seen > entry.lastSeen) entry.lastSeen = seen;
      // Artwork is keyed on the event id, so never let a null row overwrite a
      // real one just because it was grouped first.
      if (entry.eventId === null && g.eventId !== null) entry.eventId = g.eventId;

      const acc =
        entry.brawlers.get(g.brawlerId) ??
        { name: g.brawlerName, wins: 0, decided: 0, total: 0 };
      const n = g._sum.battles ?? 0;

      if (g.result === 'victory') {
        acc.wins += n;
        acc.decided += n;
      } else if (g.result === 'defeat') {
        acc.decided += n;
      }

      acc.total += n;
      entry.brawlers.set(g.brawlerId, acc);
      byMap.set(key, entry);
    }

    const out: RankedMapPicks[] = [];

    for (const entry of byMap.values()) {
      let mapWins = 0;
      let mapDecided = 0;
      let mapTotal = 0;
      for (const acc of entry.brawlers.values()) {
        mapWins += acc.wins;
        mapDecided += acc.decided;
        mapTotal += acc.total;
      }
      // Appearances, six to a battle: the map-level counts below are battles.
      const mapBattles = Math.round(mapDecided / APPEARANCES_PER_BATTLE);
      if (!only && mapBattles < MIN_SAMPLE_FOR_MAP) continue;
      // Out of rotation: its numbers are real but they describe a map nobody
      // can queue for, which is worse than showing nothing. Dropped from the
      // board; a single-map request still gets the row, so the map's own page
      // can say *why* it has no current ranking rather than implying the
      // sample is thin.
      if (!only && entry.lastSeen < rotationCutoff) continue;

      const picks: RankedMapPick[] = [...entry.brawlers]
        .filter(([, acc]) => acc.decided >= MIN_SAMPLE_FOR_MAP_PICK)
        .map(([brawlerId, acc]) => {
          const prior = priorFor(brawlerId);
          const raw = acc.decided > 0 ? acc.wins / acc.decided : 0;
          const estimate =
            (acc.wins + prior.rate * MAP_PRIOR_BATTLES) /
            (acc.decided + MAP_PRIOR_BATTLES);

          return {
            brawlerId,
            brawlerName: acc.name,
            winRate: raw,
            pickRate: mapTotal > 0 ? acc.total / mapTotal : 0,
            decidedSampleSize: acc.decided,
            score: clampRate(estimate - baseline + 0.5),
            overallScore: clampRate(prior.rate - baseline + 0.5),
            overallSampleSize: prior.decided,
          };
        })
        // Above the sample baseline or it is not a "best pick" at all.
        .filter((p) => p.score > 0.5)
        .sort((a, b) => b.score - a.score)
        .slice(0, perMap);

      out.push({
        mapName: entry.mapName,
        eventId: entry.eventId,
        mode: entry.mode,
        picks,
        sampleSize: mapBattles,
        baselineWinRate: baseline,
        mapWinRate: mapDecided > 0 ? mapWins / mapDecided : 0,
        confidence: mapConfidence(mapBattles),
        brawlersSeen: entry.brawlers.size,
        lastSeen: new Date(entry.lastSeen).toISOString(),
      });
    }

    // Maps that can say something come first, then the best-sampled of the
    // rest. A map with no qualifying pick is still worth a card: it names what
    // is in the rotation and shows how far along its sample is.
    return out.sort((a, b) => {
      if ((a.picks.length > 0) !== (b.picks.length > 0)) {
        return a.picks.length > 0 ? -1 : 1;
      }
      return b.sampleSize - a.sampleSize;
    });
  } catch (error) {
    swallow('computeRankedMapPicks', error);
    return [];
  }
}

/* ---------------------------- indexable pairings --------------------------- */

/**
 * How many brawlers, by pick rate, are popular enough for their pairings to be
 * worth indexing.
 *
 * The bound is popularity rather than sample size, and that is the whole
 * point. Measured 2026-08-24, *every* one of the 5,565 possible pairings had
 * been sampled and 4,601 cleared MIN_SAMPLE_FOR_PAIRING — so gating on
 * evidence bounds nothing, and indexing on it would have multiplied the site's
 * crawlable surface roughly eightfold.
 *
 * 2026-10-29: cut from top 30 (keep 45) to top 12 (keep 18), about 66 pages
 * instead of ~550. AdSense rejected the site as "low value content"; 550
 * templated comparisons had earned 5 search clicks in 90 days. Each of those is a server-rendered page
 * that queries the database, which is exactly what put public network transfer
 * on course to overrun its allowance in the first place.
 *
 * What actually varies is demand: people search "shelly vs colt", not
 * "gus vs buzz". Pick rate is the closest proxy the data has for that, and it
 * is self-limiting — the top 30 yields at most 435 pairings, a surface the
 * crawl budget can absorb.
 */
const PAIR_INDEX_TOP_BRAWLERS = 12;

/**
 * How far a brawler can fall before its pairings stop being indexable: the
 * other half of a sticky set.
 *
 * A pairing enters when both brawlers are in the top 30 and leaves only when
 * one drops below 45. Without the gap, the brawlers hovering around 30th --
 * two or three change every week -- flipped about sixty comparison pages a week
 * between index and noindex. Google indexed them and was then told to drop
 * them: Search Console showed ~200 such pages excluded by noindex on
 * 2026-10-16. A longer popularity window was measured first and did not help
 * (27 of 30 brawlers kept week to week over 60 days, 28 over 21).
 *
 * The set this produces is bounded by the pairings among 45 brawlers and in
 * practice stays near the 435 the top 30 gives, since a pairing must first
 * have entered from the top 30.
 */
const PAIR_INDEX_KEEP_BRAWLERS = 18;

/**
 * The pairings worth letting search engines index.
 *
 * One source of truth for two callers that must agree: the sitemap lists these,
 * and `/compare/[pair]` marks exactly these `index`. A page in the sitemap that
 * says `noindex`, or an indexable page absent from the sitemap, are both
 * contradictions a crawler has to spend budget resolving.
 *
 * Returns unordered pairs of brawler ids; the route turns them into slugs.
 */
async function computeIndexablePairs(
  previous: [number, number][] | null = null,
): Promise<[number, number][]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(RANKED_MAP_WINDOW_DAYS);

    // Popularity first, so the pairing query only considers a bounded set.
    const popular = await prisma.battleDailyStat.groupBy({
      by: ['brawlerId'],
      where: { day: { gte: since } },
      _sum: { battles: true },
      orderBy: { _sum: { battles: 'desc' } },
      take: PAIR_INDEX_KEEP_BRAWLERS,
    });
    const ids = popular.map((row) => row.brawlerId);
    if (ids.length < 2) return [];
    const top = new Set(ids.slice(0, PAIR_INDEX_TOP_BRAWLERS));
    const was = new Set((previous ?? []).map(([x, y]) => `${Math.min(x, y)}-${Math.max(x, y)}`));

    // Both sides popular, and the pairing itself actually measured. `LEAST`
    // and `GREATEST` collapse the two directions into one unordered pair, so a
    // comparison yields a single URL rather than two that mirror each other.
    const rows = await prisma.$queryRaw<{ a: number; b: number }[]>`
      SELECT LEAST(brawler_id, other_brawler_id) AS a,
             GREATEST(brawler_id, other_brawler_id) AS b
      FROM brawler_pair_daily
      WHERE side = 'enemy'
        AND day >= ${since}
        AND brawler_id = ANY(${ids}::int[])
        AND other_brawler_id = ANY(${ids}::int[])
      GROUP BY 1, 2
      HAVING SUM(battles) >= ${MIN_SAMPLE_FOR_PAIRING}
    `;

    // In: both in the top 30. Staying in: indexable last run and both still
    // in the top 45. Rows are already limited to the top 45 by the query.
    return rows
      .filter((row) => (top.has(row.a) && top.has(row.b)) || was.has(`${row.a}-${row.b}`))
      .map((row) => [row.a, row.b] as [number, number]);
  } catch (error) {
    swallow('computeIndexablePairs', error);
    return [];
  }
}

/* ------------------------------ cached reads ------------------------------ */

/**
 * Wraps a read so many renders share one query.
 *
 * Generic because there are two dozen of these and hand-writing a wrapper each
 * time is how half of them end up uncached. The cache key is the supplied
 * name plus the call arguments, so one entry exists per distinct set of
 * arguments — 106 for a per-brawler read, one for a global one.
 *
 * Deliberately NOT applied to anything keyed by player tag
 * (`getTrophyHistory`, `getTrophyPercentile`, `getPlayerBrawlerPlacements`).
 * Those answer "how am *I* doing", the person asking has usually just played,
 * and serving them an hour-old answer to save bytes is the wrong trade — their
 * pages are `noindex` and barely crawled, so they are not what costs anything.
 */
function cachedRead<A extends unknown[], R>(
  key: string,
  fn: (...args: A) => Promise<R>,
): (...args: A) => Promise<R> {
  /*
   * One computation per process for each set of arguments (2026-11-11).
   * `unstable_cache` does not dedupe a miss: every render that finds no
   * entry runs `fn` itself. Its key includes the function's compiled text,
   * so a deploy that touches this file starts every read cold, and on
   * 2026-11-11 each profile view started its own copy of the 3-minute role
   * compositions query -- 16 at once, profiles timing out -- until the
   * duplicates were cancelled by hand. Shared inside the cached function so
   * each render still goes through `unstable_cache` (and still registers its
   * revalidate on the page); only the work is shared. A joiner gets its own
   * copy, as a cache hit would: callers sort and slice what they get.
   */
  const inflight = new Map<string, Promise<R>>();
  const shared = (...args: unknown[]): Promise<R> => {
    const flightKey = JSON.stringify(args);
    const running = inflight.get(flightKey);
    if (running) return running.then((value) => structuredClone(value));
    const started = fn(...(args as A));
    inflight.set(flightKey, started);
    void started.finally(() => inflight.delete(flightKey)).catch(() => {});
    return started;
  };
  // `fn`'s text stays in the key, so a deploy that changes a read still
  // drops its old entries, as it did when `fn` itself was the callback.
  const wrapped = unstable_cache(shared, [key, fn.toString()], { revalidate: READ_CACHE_SECONDS });
  return async (...args: A) => {
    try {
      return await wrapped(...(args as unknown[]));
    } catch (error) {
      /*
       * Outside a Next server context there is no incremental cache, and
       * `unstable_cache` throws an invariant rather than degrading — so every
       * read in this file explodes the moment a plain script imports it. Same
       * family as needing `--conditions=react-server` for `server-only`, and
       * just as invisible: `tsc`, eslint and `next build` all pass, because
       * none of them run the script.
       *
       * It cost a Discord bot that reported "nothing moved" every day while
       * actually failing on every call, because the caller wrapped this in a
       * `.catch` that returned an empty list. Running uncached is exactly
       * right for a script: it runs once and exits, so there is nothing for a
       * cache to amortise.
       *
       * Matched on the specific invariant, never broadly — a real database
       * error must still reach the caller rather than being retried silently
       * and then swallowed a second time.
       */
      if (error instanceof Error && error.message.includes('incrementalCache missing')) {
        if (!scriptReads) return fn(...args);
        const memoKey = `${key}:${JSON.stringify(args)}`;
        let hit = scriptReads.get(memoKey) as Promise<R> | undefined;
        if (!hit) {
          hit = fn(...args);
          scriptReads.set(memoKey, hit);
          hit.catch(() => scriptReads?.delete(memoKey));
        }
        // A copy each time, as the data cache gives the site: callers sort
        // and slice what they get.
        return structuredClone(await hit);
      }
      throw error;
    }
  };
}

/*
 * "Running uncached is exactly right for a script" held for scripts that read
 * each thing once. The precompute does not: its 28 bracket-roster jobs each
 * began with getSkillEdge('ranked'), ~4 s computed fresh every time, about
 * 110 of the run's 176 s for those keys (2026-11-05). A script that reads
 * the same things many times, and writes nothing in between, opts in here and
 * shares each read for the rest of the process. Opt-in, not default: the
 * sampler writes between its reads and must see its own writes.
 */
let scriptReads: Map<string, Promise<unknown>> | null = null;

export function shareReadsInThisScript(): void {
  scriptReads ??= new Map();
}


/*
 * The four reads that dominate database egress, wrapped so that many renders
 * share one query. See READ_CACHE_SECONDS for the measurement behind this.
 *
 * Wrapped at the export rather than at each call site: these are read from
 * pages, opengraph images and the sitemap, and a cache that only some callers
 * remember to use is not a cache. The `compute*` functions above stay
 * uncached and unexported, so there is exactly one way to reach them.
 */

// Through `cachedRead`, not a bare `unstable_cache`, so a script (the Discord
// maps post) gets the query instead of the missing-cache invariant.
const cachedBestPicksByMode = cachedRead(
  'best-picks-by-mode',
  // `unstable_cache` serialises through JSON, and a Map does not survive that
  // — it would come back as `{}`. Entries go in and out instead, and the Map
  // is rebuilt on this side so callers see no difference.
  async (perMode: number, windowDays: number) => [
    ...(await computeBestPicksByMode(perMode, windowDays)),
  ],
);

/**
 * Best picks per mode. Identical for every map page in a mode, which is what
 * makes this the single biggest saving: one query an hour instead of one per
 * map render.
 */
export async function getBestPicksByMode(
  perMode = 3,
  windowDays = 7,
): Promise<Map<string, ModeBestPicks>> {
  return new Map(await cachedBestPicksByMode(perMode, windowDays));
}

/*
 * `cachedRead`, not `unstable_cache` directly.
 *
 * The two differ in exactly one way that matters here: outside a Next server
 * there is no incremental cache and `unstable_cache` raises an invariant
 * rather than simply not caching. `scripts/check-anchors.ts` reads this on
 * every sampler run and did nothing but throw for its first hours alive —
 * caught, downgraded to a warning, and measuring nothing. A guard that cannot
 * run is worse than no guard, because the warning it emits looks like a
 * finding.
 */
const cachedBrawlerStatsForWindow = cachedRead(
  'brawler-stats-for-window',
  async (windowDays: number, mode: string | undefined, format: TierFormat, bracket?: number) =>
    computeBrawlerStatsForWindow(windowDays, mode, format, bracket),
);

export async function getBrawlerStatsForWindow(
  windowDays: number,
  mode?: string,
  format: TierFormat = 'ranked',
  bracket?: number,
): Promise<BrawlerStatRow[]> {
  return cachedBrawlerStatsForWindow(windowDays, mode, format, bracket);
}

/** Below this many rated brawlers a bracket's list is too thin to show. */
export const MIN_RATED_FOR_BRACKET = 30;

/** How far a thin bracket may widen before falling back to every rank. */
export const BRACKET_WINDOWS = [7, 14, 21] as const;

/*
 * 21 added on 2026-10-13 for the start of a Ranked season, when everyone
 * drops and the high ranks are thin for more than a week. Three weeks of a
 * rank is still that rank's answer, and the lineup roll-up keeps 45 days.
 */

/**
 * A Ranked bracket's tier list, widened when thin, or null when even the
 * widest window is too thin to rate enough brawlers.
 *
 * The widening is for the start of a season and for the brackets the sample
 * is still filling: two weeks of a thin bracket is a better answer than one
 * week of it, and a better answer for that reader than the all-ranks list.
 * Null is the caller's cue to show every rank and say so -- never an empty or
 * half-empty list presented as the bracket's.
 */
export async function getBracketRoster(
  bracket: number,
  mode?: string,
): Promise<{ days: number; rows: BrawlerStatRow[]; scored: ScoredBrawler[] } | null> {
  /*
   * The precomputed row first (scripts/precompute.ts, after every sampler
   * run). Each call here is a couple of seconds of lineup reads, and the
   * Bubble's per-rank list makes one per mode in a row -- about ten seconds
   * cold, on 2026-10-14, for a panel opened mid-draft.
   */
  const stored = await precomputed<{ days: number; rows: BrawlerStatRow[]; scored: ScoredBrawler[] } | 'none'>(
    bracketRosterKey(bracket, mode),
  );
  if (stored === 'none') return null;
  if (stored) return stored;
  return compute_getBracketRoster(bracket, mode);
}

/**
 * A rank's all-modes list from the precompute only, or null (2026-11-11).
 * For the brawler pages' "By rank" panel: ~100 ISR pages times four ranks
 * must never fall through to the live lineup reads.
 */
export async function getStoredBracketRoster(
  bracket: number,
): Promise<{ days: number; rows: BrawlerStatRow[]; scored: ScoredBrawler[] } | null> {
  const stored = await precomputed<{ days: number; rows: BrawlerStatRow[]; scored: ScoredBrawler[] } | 'none'>(
    bracketRosterKey(bracket),
  );
  return stored && stored !== 'none' ? stored : null;
}

/** `precomputed_reads` key for one rank's list, all modes or one. */
function bracketRosterKey(bracket: number, mode?: string): string {
  return `bracket-roster:${bracket}:${mode ?? 'all'}`;
}

async function compute_getBracketRoster(
  bracket: number,
  mode?: string,
): Promise<{ days: number; rows: BrawlerStatRow[]; scored: ScoredBrawler[] } | null> {
  const edges = await getSkillEdge('ranked').catch(() => new Map<number, SkillEdge>());
  for (const days of BRACKET_WINDOWS) {
    // Whole lineups first: all six brawlers of each battle, not the sampled
    // player's one (see `ranked_lineup_daily`). The sampled players' own
    // battles are the fallback, for a window the lineup roll-up has not
    // reached yet.
    for (const read of [getLineupStats, (d: number, m?: string, b?: number) => getBrawlerStatsForWindow(d, m, 'ranked', b)]) {
      const rows = await read(days, mode, bracket);
      const scored = scoreBrawlers(rows, 'ranked', edges);
      if (scored.filter((s) => s.tier !== null).length >= MIN_RATED_FOR_BRACKET) {
        return { days, rows, scored };
      }
    }
  }
  return null;
}

/* ------------------------------ Ranked lineups ----------------------------- */

/**
 * The longest window read from `ranked_lineup_daily` alone. The roll-up holds
 * the raw window (14 days) and grows from there on the pairing window, so 14
 * is always fully covered.
 */
const LINEUP_WINDOW_DAYS = 14;

/** Brawler appearances per Ranked battle: two teams of three. */
const APPEARANCES_PER_BATTLE = 6;

/**
 * Brawler rates from whole Ranked lineups: every brawler on both teams of
 * every sampled Ranked battle (`ranked_lineup_daily`), optionally for one
 * mode and one rank bracket.
 *
 * About six times the evidence of `battle_daily_stats`, which records only
 * the sampled player's own brawler. And a cleaner one: the six players of a
 * battle are the whole lobby, so the population wins exactly half its games
 * and nothing about who is in our pool tilts the average.
 *
 * Same row shape as `computeBrawlerStatsIn`, so the scoring and its floors
 * are shared. Usage is a slot share (appearances over all appearances), the
 * same scale as one sampled pick per battle.
 */
async function computeLineupStats(
  windowDays: number,
  mode?: string,
  bracket?: number,
): Promise<BrawlerStatRow[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(windowDays);
    const [groups, names] = await Promise.all([
      prisma.rankedLineupDaily.groupBy({
        by: ['brawlerId', 'mode'],
        where: {
          day: { gte: since },
          ...(mode ? { mode } : {}),
          ...(bracket ? { rankBracket: bracket } : {}),
        },
        _sum: { wins: true, losses: true },
      }),
      brawlerNamesSince(prisma, since),
    ]);

    const nameOf = new Map(names.map((n) => [n.brawlerId, n.brawlerName]));
    const byMode = new Map<string, { wins: number; decided: number }>();
    let total = 0;
    for (const g of groups) {
      const wins = g._sum.wins ?? 0;
      const decided = wins + (g._sum.losses ?? 0);
      const acc = byMode.get(g.mode) ?? { wins: 0, decided: 0 };
      acc.wins += wins;
      acc.decided += decided;
      byMode.set(g.mode, acc);
      total += decided;
    }
    const baselineOf = (m: string) => {
      const acc = byMode.get(m);
      return acc && acc.decided > 0 ? acc.wins / acc.decided : 0.5;
    };

    const per = new Map<number, { wins: number; decided: number; expected: number }>();
    for (const g of groups) {
      const wins = g._sum.wins ?? 0;
      const decided = wins + (g._sum.losses ?? 0);
      const acc = per.get(g.brawlerId) ?? { wins: 0, decided: 0, expected: 0 };
      acc.wins += wins;
      acc.decided += decided;
      acc.expected += decided * baselineOf(g.mode);
      per.set(g.brawlerId, acc);
    }

    const snapshotDate = toIsoDate(new Date());
    return [...per].map(([brawlerId, acc]) => ({
      brawlerId,
      brawlerName: nameOf.get(brawlerId) ?? `Brawler ${brawlerId}`,
      snapshotDate,
      winRate: acc.decided > 0 ? acc.wins / acc.decided : null,
      baselineWinRate: acc.decided > 0 ? acc.expected / acc.decided : 0.5,
      usageRate: total > 0 ? acc.decided / total : null,
      avgTrophies: null,
      avgRank: null,
      sampleSize: acc.decided,
      decidedSampleSize: acc.decided,
      ownerSampleSize: 0,
      windowDays,
    }));
  } catch (error) {
    swallow('computeLineupStats', error);
    return [];
  }
}

const cachedLineupStats = cachedRead('lineup-stats', computeLineupStats);

export async function getLineupStats(
  windowDays: number,
  mode?: string,
  bracket?: number,
): Promise<BrawlerStatRow[]> {
  return cachedLineupStats(windowDays, mode, bracket);
}

/**
 * Below this many decided appearances on a map at one rank, a brawler's
 * rank-and-map record is all prior: the map's all-ranks estimate moved by how
 * the brawler does at that rank everywhere.
 *
 * 300 since 2026-12-15 (60 before): fitted on 17 and 14 days of every map at
 * Mythic, Legendary and Masters and checked on the days after, it predicted
 * them better (error 2.90 against 2.94 points, and 2.29 against 2.34).
 */
const BRACKET_MAP_PRIOR_BATTLES = 300;

/**
 * Battles a brawler needs at the rank, on the map, to be listed at all.
 *
 * The estimate itself leans on every rank, but a brawler that rank barely
 * takes on a map is not an answer for that rank's draft -- measured
 * 2026-10-13, Gale sat in Legendary's top ten on Hideout on 2 Legendary
 * battles, carried by other ranks. Twenty keeps lists full (each map has a
 * deep pool) and lets more qualify as the rank's battles accumulate.
 */
const BRACKET_MAP_MIN_RANK_BATTLES = 20;

/**
 * And the share of the rank's picks on the map it needs to be recommended
 * (2026-12-15). A fixed floor of twenty stopped meaning anything once a map
 * had tens of thousands of games: Bea led Legendary on Center Stage on 404
 * battles while the tier list had her in B, and Juju led Mythic on 80. In the
 * same test as the prior above, the picks with this floor won as much in the
 * following days as the picks without it, and every map kept twelve or more.
 */
const BRACKET_MAP_MIN_RANK_SHARE = 0.002;

/**
 * Ranked map picks for one rank bracket, from whole lineups.
 *
 * A map at one rank is the thinnest slice there is -- a few hundred battles a
 * week -- so it is not ranked on its own. Each brawler starts from its
 * all-ranks estimate on the map, moved by the difference between its form at
 * this rank and at every rank (a brawler strong everywhere but weaker in
 * Legendary is that much weaker on every map in Legendary). Then this rank's
 * own battles on the map pull it toward what actually happened, with more
 * weight the more there are. As the rank's data on a map grows, it takes over.
 *
 * Same shape as `getRankedMapPicks`, so the panel and the pages draw it
 * unchanged.
 */
async function computeBracketMapPicks(
  bracket: number,
  perMap = 3,
  windowDays = RANKED_MAP_WINDOW_DAYS,
  /** Below-average brawlers too, for a whole tier list rather than picks. */
  everyone = false,
): Promise<RankedMapPicks[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(windowDays);
    const [rows, names, eventRows] = await Promise.all([
      prisma.rankedLineupDaily.groupBy({
        by: ['mode', 'mapName', 'rankBracket', 'brawlerId'],
        where: { day: { gte: since } },
        _sum: { wins: true, losses: true },
        _max: { lastBattleTime: true },
      }),
      brawlerNamesSince(prisma, since),
      prisma.battleDailyStat.groupBy({
        by: ['mapName', 'eventId'],
        where: { day: { gte: since }, mapName: { not: null }, eventId: { not: null } },
      }),
    ]);
    const nameOf = new Map(names.map((n) => [n.brawlerId, n.brawlerName]));
    const eventOf = new Map(eventRows.map((r) => [r.mapName, r.eventId]));

    type Tally = { wins: number; decided: number };
    const add = <K,>(m: Map<K, Tally>, k: K, w: number, d: number) => {
      const acc = m.get(k) ?? { wins: 0, decided: 0 };
      acc.wins += w;
      acc.decided += d;
      m.set(k, acc);
    };

    const overallAll = new Map<number, Tally>();
    const overallRank = new Map<number, Tally>();
    const mapAll = new Map<string, Tally>();
    const mapRank = new Map<string, Tally>();
    const maps = new Map<string, { mode: string; mapName: string; lastSeen: number; all: number; rank: number }>();

    for (const r of rows) {
      const w = r._sum.wins ?? 0;
      const d = w + (r._sum.losses ?? 0);
      if (d === 0) continue;
      const mine = r.rankBracket === bracket;
      add(overallAll, r.brawlerId, w, d);
      if (mine) add(overallRank, r.brawlerId, w, d);
      if (!r.mapName) continue;
      const mk = `${r.mapName}::${r.mode}`;
      add(mapAll, `${mk}::${r.brawlerId}`, w, d);
      if (mine) add(mapRank, `${mk}::${r.brawlerId}`, w, d);
      const m = maps.get(mk) ?? { mode: r.mode, mapName: r.mapName, lastSeen: 0, all: 0, rank: 0 };
      m.lastSeen = Math.max(m.lastSeen, r._max.lastBattleTime?.getTime() ?? 0);
      m.all += d;
      if (mine) m.rank += d;
      maps.set(mk, m);
    }

    let popWins = 0;
    let popDecided = 0;
    for (const t of overallAll.values()) {
      popWins += t.wins;
      popDecided += t.decided;
    }
    if (popDecided === 0) return [];
    const baseline = popWins / popDecided;
    const shrink = (t: Tally | undefined, toward: number, k: number) =>
      t ? (t.wins + toward * k) / (t.decided + k) : toward;

    // A brawler's form at every rank, and at this one shrunk toward it.
    const formAll = (id: number) => shrink(overallAll.get(id), baseline, PRIOR_BATTLES);
    const formRank = (id: number) => shrink(overallRank.get(id), formAll(id), PRIOR_BATTLES);

    const rotationCutoff = Date.now() - MAP_ROTATION_GRACE_DAYS * 86_400_000;
    const out: RankedMapPicks[] = [];

    for (const [mk, m] of maps) {
      if (m.all < MIN_SAMPLE_FOR_MAP || m.lastSeen < rotationCutoff) continue;
      const useRankShare = m.rank >= 300;
      // A whole tier list (`everyone`) weighs how often a brawler is played itself.
      const minBattles = Math.max(BRACKET_MAP_MIN_RANK_BATTLES, everyone ? 0 : m.rank * BRACKET_MAP_MIN_RANK_SHARE);
      const picks: RankedMapPick[] = [];
      for (const [key, all] of mapAll) {
        if (!key.startsWith(`${mk}::`)) continue;
        if (all.decided < MIN_SAMPLE_FOR_MAP_PICK) continue;
        const id = Number(key.slice(mk.length + 2));
        const prior = formAll(id);
        const onMap = shrink(all, prior, MAP_PRIOR_BATTLES);
        const target = clampRate(onMap + (formRank(id) - prior));
        const own = mapRank.get(key);
        if (!own || own.decided < minBattles) continue;
        const estimate = shrink(own, target, BRACKET_MAP_PRIOR_BATTLES);
        picks.push({
          brawlerId: id,
          brawlerName: nameOf.get(id) ?? `Brawler ${id}`,
          winRate: own && own.decided > 0 ? own.wins / own.decided : all.wins / all.decided,
          pickRate: useRankShare ? (own?.decided ?? 0) / m.rank : all.decided / m.all,
          decidedSampleSize: own?.decided ?? 0,
          score: clampRate(estimate - baseline + 0.5),
          overallScore: clampRate(formRank(id) - baseline + 0.5),
          overallSampleSize: overallRank.get(id)?.decided ?? 0,
          allRanksSampleSize: all.decided,
        });
      }
      out.push({
        mapName: m.mapName,
        eventId: eventOf.get(m.mapName) ?? null,
        mode: m.mode,
        picks: picks
          .filter((p) => everyone || p.score > 0.5)
          .sort((a, b) => b.score - a.score)
          .slice(0, perMap),
        sampleSize: Math.round(m.rank / APPEARANCES_PER_BATTLE),
        baselineWinRate: baseline,
        mapWinRate: 0.5,
        confidence: mapConfidence(m.rank / APPEARANCES_PER_BATTLE),
        brawlersSeen: picks.length,
        lastSeen: new Date(m.lastSeen).toISOString(),
      });
    }
    return out.sort((a, b) => b.sampleSize - a.sampleSize);
  } catch (error) {
    swallow('computeBracketMapPicks', error);
    return [];
  }
}

const cachedBracketMapPicks = cachedRead(
  'bracket-map-picks',
  (bracket: number, perMap: number, windowDays: number) => computeBracketMapPicks(bracket, perMap, windowDays),
);

/** One map's whole tier list at one rank. */
export interface BracketMapTiers {
  mapName: string;
  mode: string;
  eventId: number | null;
  /** Battles at this rank on this map. */
  battles: number;
  brawlers: {
    brawlerId: number;
    brawlerName: string;
    tier: Tier;
    score: number;
    winRate: number;
    pickRate: number;
    battles: number;
  }[];
}

/**
 * Every Ranked map's tier list at one rank, for the per-map Shorts
 * (2026-12-11). The same map estimate the site's "By rank" picks use, put
 * through the tier lists' own score, so a letter means here what it means on
 * the site. Uncached and heavy: for jobs, never for a page.
 */
export async function computeBracketMapTiers(
  bracket: number,
  windowDays = RANKED_MAP_WINDOW_DAYS,
): Promise<BracketMapTiers[]> {
  const [maps, edges] = await Promise.all([
    computeBracketMapPicks(bracket, Infinity, windowDays, true),
    getSkillEdge('ranked').catch(() => new Map<number, SkillEdge>()),
  ]);
  return maps.map((m) => ({
    mapName: m.mapName,
    mode: m.mode,
    eventId: m.eventId,
    battles: m.sampleSize,
    brawlers: m.picks
      .map((p) => {
        const score = metaScore(p.score, p.pickRate, 'ranked', edges.get(p.brawlerId)?.edge ?? null) ?? 0;
        return {
          brawlerId: p.brawlerId,
          brawlerName: p.brawlerName,
          tier: assignTierFromScore(score) ?? ('F' as Tier),
          score,
          winRate: p.score,
          pickRate: p.pickRate,
          battles: p.decidedSampleSize,
        };
      })
      .sort((a, b) => b.score - a.score),
  }));
}

export async function getBracketMapPicks(
  bracket: number,
  perMap = 3,
  windowDays = RANKED_MAP_WINDOW_DAYS,
): Promise<RankedMapPicks[]> {
  // The depths the site and the Bubble ask for are precomputed; any other
  // shape is computed (and cached) as before.
  if (windowDays === RANKED_MAP_WINDOW_DAYS && PRECOMPUTED_MAP_DEPTHS.includes(perMap)) {
    const stored = await precomputed<RankedMapPicks[]>(`bracket-map-picks:${bracket}:${perMap}`);
    if (stored) return stored;
  }
  return cachedBracketMapPicks(bracket, perMap, windowDays);
}

/*
 * One map's every brawler at one rank, below-average ones too (Bubble 2.6,
 * 2026-12-25): the draft bar shows the player's own pick with its number
 * wherever it stands, and warns when it is weak there. The picks above keep
 * only the brawlers over 50%, so the bar showed no number on about three
 * quarters of the roster. The same estimate as the picks; only that map's
 * list is kept, so an entry stays small. One grouped read per rank and map,
 * about half a second, and only when the player's brawler is not a pick.
 */
const cachedBracketMapEveryone = cachedRead(
  'bracket-map-everyone',
  async (bracket: number, mapName: string, windowDays: number) =>
    (await computeBracketMapPicks(bracket, Infinity, windowDays, true)).find((m) => m.mapName === mapName)?.picks ?? [],
);

export async function getBracketMapEveryone(bracket: number, mapName: string): Promise<RankedMapPick[]> {
  return cachedBracketMapEveryone(bracket, mapName, RANKED_MAP_WINDOW_DAYS);
}

/**
 * Brawler rates over a fixed historical range, for the patch scoreboard.
 *
 * Keyed on the two ISO dates, which is what makes it safe to cache: a patch's
 * window is a pair of days in the past and never moves, so an entry written
 * once stays correct forever. That is the opposite of the trailing windows
 * above, whose answer changes every time the sampler runs, and it is why this
 * has its own wrapper rather than sharing theirs.
 *
 * Bounded by the number of updates the roll-up can still see -- four months of
 * `battle_daily_stats` is at most a handful of monthly patches, two ranges
 * each.
 */
/**
 * One rank's per-map picks from the precompute only, or null (2026-11-11).
 * For the map pages' "By rank" panel: hundreds of ISR map pages must never
 * fall through to the live per-rank lineup reads.
 */
export async function getStoredBracketMapPicks(bracket: number): Promise<RankedMapPicks[] | null> {
  return precomputed<RankedMapPicks[]>(`bracket-map-picks:${bracket}:20`);
}

const cachedBrawlerStatsForRange = cachedRead(
  'brawler-stats-for-range',
  async (startIso: string, endIso: string, format: TierFormat) =>
    computeBrawlerStatsIn(
      { gte: new Date(`${startIso}T00:00:00Z`), lt: new Date(`${endIso}T00:00:00Z`) },
      Math.max(
        1,
        Math.round(
          (Date.parse(`${endIso}T00:00:00Z`) - Date.parse(`${startIso}T00:00:00Z`)) / 86_400_000,
        ),
      ),
      undefined,
      format,
    ),
);

export async function getBrawlerStatsForRange(
  startIso: string,
  endIso: string,
  format: TierFormat = 'ranked',
): Promise<BrawlerStatRow[]> {
  return cachedBrawlerStatsForRange(startIso, endIso, format);
}

const cachedFilterableModes = unstable_cache(
  async (windowDays: number, minBattles: number, format: TierFormat) =>
    computeFilterableModes(windowDays, minBattles, format),
  ['filterable-modes'],
  { revalidate: READ_CACHE_SECONDS },
);

export async function getFilterableModes(
  windowDays = 21,
  minBattles = 150,
  format: TierFormat = 'ranked',
): Promise<{ mode: string; battles: number }[]> {
  return cachedFilterableModes(windowDays, minBattles, format);
}

const cachedRankedMapPicks = cachedRead(
  'ranked-map-picks',
  async (
    perMap: number,
    windowDays: number,
    only: { mapName: string; mode?: string } | undefined,
  ) => computeRankedMapPicks(perMap, windowDays, only),
);

/**
 * When each Ranked map was last played, ignoring the rotation cut-off.
 *
 * `getRankedMapPicks` drops a map once it has gone `MAP_ROTATION_GRACE_DAYS`
 * without a sighting, which is right for a board that claims to show the
 * current rotation. The cost is that the page then cannot tell two very
 * different situations apart: a map that has never been sampled, and one the
 * game rotated out days ago.
 *
 * They read identically on screen and only one of them is going to change.
 * Measured 2026-08-31: the season pool listed 30 maps, 26 of which were played
 * every day, while Crystal Arcade, Pit Stop, Safe(r) Zone and Rustic Arcade
 * stopped appearing between the 25th and the 26th. All four still showed "no
 * sampled battles yet", which promises data that is not coming.
 *
 * Carries the event id too, which is the only way to show artwork for a map
 * that has left every rotation. The page normally takes art from the active
 * map catalogue, and that catalogue only lists what is currently live — so
 * Safe(r) Zone, out of Ranked *and* off the ladder, rendered with no picture
 * and no link while the other three retired maps kept theirs. Brawlify's map
 * data is keyed by event id and does include retired maps, so our own battle
 * history is enough to find it again.
 *
 * Keyed on mode and map exactly as the roll-up stores them; callers slugify.
 */
/**
 * Ranked battles per map over the last 36 hours: the input to
 * `rotationMaps` (lib/ranked-rotation), which decides which maps are in the
 * live rotation from what is actually being played.
 */
export interface RecentRankedMap {
  mode: string;
  mapName: string;
  battles: number;
  lastSeen: string;
}

async function compute_getRankedRecentMaps(): Promise<RecentRankedMap[]> {
  const prisma = getPrisma();
  if (!prisma) return [];
  try {
    const rows = await prisma.$queryRaw<{ mode: string; map_name: string; battles: bigint; last_seen: Date }[]>`
      SELECT mode, map_name, sum(battles) AS battles, max(last_battle_time) AS last_seen
      FROM battle_daily_stats
      WHERE battle_type IN ('soloRanked', 'teamRanked')
        AND map_name IS NOT NULL
        AND day >= current_date - 2
        AND last_battle_time >= now() - interval '36 hours'
      GROUP BY 1, 2
    `;
    return rows.map((r) => ({
      mode: r.mode,
      mapName: r.map_name,
      battles: Number(r.battles),
      lastSeen: new Date(r.last_seen).toISOString(),
    }));
  } catch (error) {
    swallow('getRankedRecentMaps', error);
    return [];
  }
}
export const getRankedRecentMaps = cachedRead('ranked-recent-maps', compute_getRankedRecentMaps);

export async function getRankedMapLastSeen(
  windowDays = RANKED_MAP_WINDOW_DAYS,
): Promise<{ mode: string; mapName: string; lastSeen: string; eventId: number | null }[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.battleDailyStat.groupBy({
      by: ['mode', 'mapName', 'eventId'],
      where: {
        battleType: { in: [...COMPETITIVE_BATTLE_TYPES] },
        day: { gte: windowStartUtc(windowDays) },
        mapName: { not: null },
      },
      _max: { lastBattleTime: true },
    });

    // Grouping by event id splits a map across however many ids it has been
    // filed under, so fold back to one row each and keep the most recent.
    const byMap = new Map<string, { mode: string; mapName: string; lastSeen: string; eventId: number | null }>();
    for (const row of rows) {
      const seen = row._max.lastBattleTime;
      if (!row.mapName || !seen) continue;
      const key = `${row.mode}|${row.mapName}`;
      const iso = seen.toISOString();
      const held = byMap.get(key);
      if (!held || iso > held.lastSeen) {
        byMap.set(key, { mode: row.mode, mapName: row.mapName, lastSeen: iso, eventId: row.eventId });
      }
    }
    return [...byMap.values()];
  } catch (error) {
    swallow('getRankedMapLastSeen', error);
    return [];
  }
}

/* --------------------------- role compositions ---------------------------- */

/**
 * How the shapes of a team perform, by role rather than by brawler.
 *
 * The sample stores both teams of every competitive battle, and until now only
 * pairs were ever read from it. Identity-level trios are not supportable and
 * will not be soon: there are ~187,000 possible three-brawler teams against
 * 166,720 sampled battles, so the average trio has been seen ten times and
 * exactly one has passed fifty. Measured 2026-08-31.
 *
 * Roles collapse that. There are seven classes, so ~120 distinct shapes, and
 * 76 of them clear 200 battles — enough for a number that means something.
 * This is the level the data actually supports, and it happens to be the level
 * a drafter thinks at: nobody asks whether Brock-Piper-Poco wins, they ask
 * whether two marksmen and a support wins.
 *
 * Baseline-adjusted, and that matters more here than anywhere else on the
 * site. Every comp's raw win rate sits above 50% because each battle is
 * counted from a sampled player's point of view and sampled players are
 * stronger than average — so read raw, a 56% comp looks good while actually
 * being below the sample's own average. `normalizeWinRate` re-centres on the
 * baseline, so 50% here means "exactly average for this sample" and the
 * numbers are comparable with the tier list rather than merely adjacent to it.
 */

/** Below this a comp's rate is noise dressed as a finding. */
const MIN_BATTLES_FOR_COMP = 200;

export interface RoleComposition {
  /** The three roles, alphabetical, so one shape has one key. */
  roles: string[];
  /** Baseline-adjusted: 0.5 is exactly average for the sample. */
  score: number;
  /** Raw share of decided battles won, before adjustment. */
  winRate: number;
  decided: number;
}

async function compute_getRoleCompositions(
  windowDays = RANKED_MAP_WINDOW_DAYS,
): Promise<{ comps: RoleComposition[]; baseline: number } | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const [catalog, rows] = await Promise.all([
      getBrawlerCatalog().catch(() => null),
      prisma.$queryRaw<{ comp: number[]; result: string; n: bigint }[]>`
        SELECT (SELECT array_agg(x ORDER BY x)
                FROM unnest(brawler_id || ally_brawler_ids) x) AS comp,
               result,
               count(*) AS n
        FROM battle_team_samples
        WHERE battle_type = ANY(${[...COMPETITIVE_BATTLE_TYPES]}::text[])
          AND array_length(ally_brawler_ids, 1) = 2
          AND result IN ('victory', 'defeat')
          AND battle_time >= ${windowStartUtc(windowDays)}
        GROUP BY 1, 2
      `,
    ]);
    if (!catalog || rows.length === 0) return null;

    const roleOf = new Map(catalog.all.map((b) => [b.id, b.className]));

    const byShape = new Map<string, { roles: string[]; wins: number; decided: number }>();
    let wins = 0;
    let decided = 0;

    for (const row of rows) {
      // A brawler with no class would make the shape a lie rather than a
      // guess, so the whole battle is skipped.
      const roles = row.comp.map((id) => roleOf.get(id) ?? null);
      if (roles.some((r) => r === null)) continue;

      const key = (roles as string[]).slice().sort().join(' + ');
      const n = Number(row.n);
      const entry = byShape.get(key) ?? { roles: key.split(' + '), wins: 0, decided: 0 };
      entry.decided += n;
      decided += n;
      if (row.result === 'victory') {
        entry.wins += n;
        wins += n;
      }
      byShape.set(key, entry);
    }

    if (decided === 0) return null;
    const baseline = wins / decided;

    const comps = [...byShape.values()]
      .filter((c) => c.decided >= MIN_BATTLES_FOR_COMP)
      .map((c) => {
        const raw = c.wins / c.decided;
        return {
          roles: c.roles,
          score: normalizeWinRate(raw, baseline, c.decided) ?? 0.5,
          winRate: raw,
          decided: c.decided,
        };
      })
      .sort((a, b) => b.score - a.score);

    return { comps, baseline };
  } catch (error) {
    swallow('compute_getRoleCompositions', error);
    return null;
  }
}

export const getRoleCompositions = cachedRead('role-compositions', compute_getRoleCompositions);

export async function getRankedMapPicks(
  perMap = 3,
  windowDays = RANKED_MAP_WINDOW_DAYS,
  only?: { mapName: string; mode?: string },
): Promise<RankedMapPicks[]> {
  return cachedRankedMapPicks(perMap, windowDays, only);
}

/* The reads above, cached. See `cachedRead`. */
export const getBrawlerSplits = cachedRead('brawler-splits', compute_getBrawlerSplits);
export const getBrawlerPairings = cachedRead('brawler-pairings', compute_getBrawlerPairings);
const cachedTeamComps = cachedRead('team-comps', compute_getTeamComps);

/** The site's comps: the precomputed row, else computed live. */
export async function getTeamComps(limit = 12): Promise<ModeComps[]> {
  return (await precomputed<ModeComps[]>(`team-comps:${limit}`)) ?? cachedTeamComps(limit);
}

/**
 * Ranked trio floors for the bubble's Team comp tab.
 *
 * Looser than the site's per-mode comps on a map, because a map is a much
 * thinner slice: measured on 2026-10-09, the strict 40-battle / 15-player bar
 * left three or more Ranked trios on only six maps, while 15 / 8 covered about
 * eighteen -- every busy Knockout and Brawl Ball map. Thin samples are not
 * hidden; they carry their battle count and the panel labels them, and the
 * win rates are shrunk toward the map's baseline either way.
 */
const MIN_RANKED_MAP_COMP_BATTLES = 15;
const MIN_RANKED_MAP_COMP_PLAYERS = 8;
/** A map needs at least this many trios over the floor to get its own list. */
const MIN_RANKED_MAP_COMPS = 3;

export interface RankedComps {
  /** Per Ranked map with enough trios of its own. */
  maps: { mode: string; mapName: string; baseline: number; comps: TeamComp[] }[];
  /** Per mode, the fallback for maps without enough data. */
  modes: ModeComps[];
}

/**
 * The trios that win in Ranked, per map and per mode.
 *
 * Ranked only -- team and solo queue -- because the bubble is opened in a
 * Ranked draft and the question is which three to take *there*. Solo-queue
 * teams are matched at random, which makes them the cleaner half of the
 * sample for "do these three work together".
 *
 * Judged against the map's (or mode's) own win rate and shrunk toward it, as
 * the site's comps are, so a 15-battle trio has to be genuinely better to
 * outrank a 100-battle one.
 */
async function compute_getRankedComps(limit = 8, bracket?: number): Promise<RankedComps> {
  const prisma = getPrisma();
  if (!prisma) return { maps: [], modes: [] };

  try {
    const since = windowStartUtc(COMP_WINDOW_DAYS);

    /*
     * Both groupings in one pass, filtered in the database. Unfiltered, the
     * trio rows ran to about 650,000 on 2026-10-09 -- every pairing anyone
     * played once -- of which about 3,400 clear the floors. `per_mode` is
     * GROUPING(map_name): 1 on the per-mode rows, where the map is rolled up
     * rather than unknown, so a battle with no recorded map can never pose as
     * a mode total.
     */
    /*
     * Solo and Team Ranked (COMPETITIVE_BATTLE_TYPES). Until 2026-10-13 this
     * read 'ranked' and 'soloRanked', but 'ranked' is the trophy ladder's
     * battle type: half the Ranked trios were ladder games, and Team Ranked
     * was missing. Both teams count in Solo Ranked; see `trioObservations`.
     */
    const obs = trioObservations(since, COMPETITIVE_BATTLE_TYPES, bracket);
    const [totals, trios] = await Promise.all([
      prisma.$queryRaw<
        { mode: string; map_name: string | null; per_mode: number; wins: bigint; decided: bigint }[]
      >`
        WITH ${obs}
        SELECT mode, NULLIF(map_name, '') AS map_name, GROUPING(NULLIF(map_name, '')) AS per_mode,
          COUNT(*) FILTER (WHERE won) AS wins,
          COUNT(*) AS decided
        FROM trio_obs
        GROUP BY GROUPING SETS ((mode, NULLIF(map_name, '')), (mode))
      `,
      prisma.$queryRaw<
        {
          mode: string;
          map_name: string | null;
          per_mode: number;
          trio: number[];
          wins: bigint;
          decided: bigint;
          players: bigint;
        }[]
      >`
        WITH ${obs},
        teams AS (SELECT mode, NULLIF(map_name, '') AS map_name, observer, trio, won FROM trio_obs)
        SELECT mode, map_name, GROUPING(map_name) AS per_mode, trio,
          COUNT(*) FILTER (WHERE won) AS wins,
          COUNT(*) AS decided,
          COUNT(DISTINCT observer) AS players
        FROM teams
        GROUP BY GROUPING SETS ((mode, map_name, trio), (mode, trio))
        HAVING (GROUPING(map_name) = 0 AND map_name IS NOT NULL
                AND COUNT(*) >= ${MIN_RANKED_MAP_COMP_BATTLES}
                AND COUNT(DISTINCT observer) >= ${MIN_RANKED_MAP_COMP_PLAYERS})
            OR (GROUPING(map_name) = 1
                AND COUNT(*) >= ${MIN_SAMPLE_FOR_COMP}
                AND COUNT(DISTINCT observer) >= ${MIN_DISTINCT_PLAYERS_FOR_COMP})
      `,
    ]);

    return assembleRankedComps(totals, trios, limit);
  } catch (error) {
    swallow('compute_getRankedComps', error);
    return { maps: [], modes: [] };
  }
}

type RankedCompTotalRow = { mode: string; map_name: string | null; per_mode: number; wins: bigint; decided: bigint };
type RankedCompTrioRow = RankedCompTotalRow & { trio: number[]; players: bigint };

/** Ranked-comp rows into per-map and per-mode lists: shared by the live query and the precompute's single pass. */
function assembleRankedComps(totals: RankedCompTotalRow[], trios: RankedCompTrioRow[], limit: number): RankedComps {
  const keyOf = (r: { mode: string; map_name: string | null; per_mode: number }) =>
    Number(r.per_mode) === 1 ? `${r.mode}|` : `${r.mode}|${r.map_name ?? ''}`;

  const baselines = new Map<string, { baseline: number; decided: number }>();
  for (const t of totals) {
    // A per-map row for battles with no recorded map would key as the mode
    // total ("mode|") and could overwrite it.
    if (Number(t.per_mode) === 0 && t.map_name === null) continue;
    const decided = Number(t.decided);
    baselines.set(keyOf(t), {
      baseline: decided > 0 ? Number(t.wins) / decided : 0.5,
      decided,
    });
  }

  const lists = new Map<string, TeamComp[]>();
  for (const r of trios) {
    const key = keyOf(r);
    const base = baselines.get(key)?.baseline ?? 0.5;
    const battles = Number(r.decided);
    const winRate = Number(r.wins) / battles;
    const list = lists.get(key) ?? [];
    list.push({
      brawlerIds: r.trio,
      battles,
      players: Number(r.players),
      winRate,
      normalizedWinRate: normalizeWinRate(winRate, base, battles),
      edge: winRate - base,
    });
    lists.set(key, list);
  }

  const best = (comps: TeamComp[]) =>
    comps
      .sort((a, b) => (b.normalizedWinRate ?? 0) - (a.normalizedWinRate ?? 0))
      .slice(0, limit);

  const maps: RankedComps['maps'] = [];
  const modes: ModeComps[] = [];
  for (const [key, comps] of lists) {
    const [mode, mapName] = key.split('|');
    const base = baselines.get(key);
    if (mapName) {
      if (comps.length < MIN_RANKED_MAP_COMPS) continue;
      maps.push({ mode, mapName, baseline: base?.baseline ?? 0.5, comps: best(comps) });
    } else {
      modes.push({
        mode,
        baseline: base?.baseline ?? 0.5,
        sampleSize: base?.decided ?? 0,
        comps: best(comps),
      });
    }
  }
  return { maps, modes };
}

/**
 * Every comps list the precompute stores, from one pass over the raw rows
 * (2026-11-05).
 *
 * The precompute used to run `compute_getTeamComps` once and
 * `compute_getRankedComps` six times (all ranks at 8 and 30, then each of the
 * four brackets), and each of those ran two queries that rebuilt the same
 * trio observations: fourteen scans of fourteen days of team rows, ~760 s of
 * a two-core box every two hours. Here they are built once, with the lobby's
 * bracket attached, and every list is a grouping of that one set: 175 s on
 * the same data.
 *
 * The bracket comes from a join to battle_samples. Postgres estimates the
 * team rows at ~0.5% of their real number (it cannot see through
 * `array_length(...) = 2`), so it chose a nested loop: one index probe per
 * row, 4.4 million per bracket. Nested loops are off for this transaction so
 * it hashes the join instead, and parallel workers too: a parallel hash this
 * size needs more shared memory than the container's 64 MB /dev/shm.
 *
 * Same rows and floors as the two functions above. One difference, by
 * construction: a battle seen by several pool players is kept once across
 * all battle types, preferring a copy that carries a lobby rank, rather than
 * once per query.
 */
interface CompsBundle {
  team: (limit: number) => ModeComps[];
  ranked: (bracket: number, limit: number) => RankedComps;
}

type CompsBundleRow = {
  kind: 'ranked-total' | 'ranked-trio' | 'team-total' | 'team-trio';
  bracket: number | null;
  all_ranks: number;
  mode: string;
  map_name: string | null;
  per_mode: number;
  trio: number[] | null;
  wins: bigint;
  decided: bigint;
  players: bigint | null;
};

const EMPTY_COMPS_BUNDLE: CompsBundle = { team: () => [], ranked: () => ({ maps: [], modes: [] }) };

export async function computeCompsBundle(): Promise<CompsBundle> {
  const prisma = getPrisma();
  if (!prisma) return EMPTY_COMPS_BUNDLE;

  try {
    const since = windowStartUtc(COMP_WINDOW_DAYS);
    /*
     * 256 MB of sort memory for this one transaction (2026-11-11). At the
     * server's 16 MB default its DISTINCT ON and grouping sorts spilled to
     * disk: measured on three days of data, 95 s at 16 MB against 57 s at
     * 256 MB, warm. The full fortnight had grown past five minutes.
     */
    const [, , , rows] = await prisma.$transaction([
      prisma.$executeRaw`SET LOCAL enable_nestloop = off`,
      prisma.$executeRaw`SET LOCAL max_parallel_workers_per_gather = 0`,
      prisma.$executeRaw`SET LOCAL work_mem = '256MB'`,
      prisma.$queryRaw<CompsBundleRow[]>`
        WITH obs AS MATERIALIZED (
          SELECT DISTINCT ON (o.battle_time, o.map_name, o.trio) o.*
          FROM (
            SELECT t.battle_time, t.battle_type, t.mode, COALESCE(t.map_name, '') AS map_name, t.player_tag AS observer,
                   (SELECT array_agg(x ORDER BY x) FROM unnest(t.ally_brawler_ids || t.brawler_id) x) AS trio,
                   t.result = 'victory' AS won, s.lobby_rank
            FROM battle_team_samples t
            LEFT JOIN battle_samples s ON s.battle_key = t.battle_key
            WHERE t.battle_time >= ${since}
              AND t.battle_type = ANY(${[...TEAM_BATTLE_TYPES]}::text[])
              AND array_length(t.ally_brawler_ids, 1) = 2
              AND t.result IN ('victory', 'defeat')
            UNION ALL
            SELECT t.battle_time, t.battle_type, t.mode, COALESCE(t.map_name, ''), t.player_tag,
                   (SELECT array_agg(x ORDER BY x) FROM unnest(t.enemy_brawler_ids) x),
                   t.result = 'defeat', s.lobby_rank
            FROM battle_team_samples t
            LEFT JOIN battle_samples s ON s.battle_key = t.battle_key
            WHERE t.battle_time >= ${since}
              AND t.battle_type = 'soloRanked'
              AND array_length(t.enemy_brawler_ids, 1) = 3
              AND t.result IN ('victory', 'defeat')
          ) o
          ORDER BY o.battle_time, o.map_name, o.trio, o.lobby_rank NULLS LAST
        ),
        ranked AS (
          SELECT mode, NULLIF(map_name, '') AS map_name, observer, trio, won,
                 CASE WHEN lobby_rank IS NULL THEN NULL WHEN lobby_rank <= 12 THEN 1 WHEN lobby_rank <= 15 THEN 2
                      WHEN lobby_rank <= 18 THEN 3 ELSE 4 END AS bracket
          FROM obs
          WHERE battle_type = ANY(${[...COMPETITIVE_BATTLE_TYPES]}::text[])
        )
        SELECT 'ranked-total' AS kind, bracket, GROUPING(bracket) AS all_ranks, mode, map_name,
               GROUPING(map_name) AS per_mode, NULL::int[] AS trio,
               COUNT(*) FILTER (WHERE won) AS wins, COUNT(*) AS decided, NULL::bigint AS players
        FROM ranked
        GROUP BY GROUPING SETS ((bracket, mode, map_name), (bracket, mode), (mode, map_name), (mode))
        UNION ALL
        SELECT 'ranked-trio', bracket, GROUPING(bracket), mode, map_name, GROUPING(map_name), trio,
               COUNT(*) FILTER (WHERE won), COUNT(*), COUNT(DISTINCT observer)
        FROM ranked
        GROUP BY GROUPING SETS ((bracket, mode, map_name, trio), (bracket, mode, trio), (mode, map_name, trio), (mode, trio))
        HAVING (GROUPING(map_name) = 0 AND map_name IS NOT NULL
                AND COUNT(*) >= ${MIN_RANKED_MAP_COMP_BATTLES}
                AND COUNT(DISTINCT observer) >= ${MIN_RANKED_MAP_COMP_PLAYERS})
            OR (GROUPING(map_name) = 1
                AND COUNT(*) >= ${MIN_SAMPLE_FOR_COMP}
                AND COUNT(DISTINCT observer) >= ${MIN_DISTINCT_PLAYERS_FOR_COMP})
        UNION ALL
        SELECT 'team-total', NULL, 1, mode, NULL, 1, NULL, COUNT(*) FILTER (WHERE won), COUNT(*), NULL
        FROM obs
        GROUP BY mode
        UNION ALL
        SELECT 'team-trio', NULL, 1, mode, NULL, 1, trio, COUNT(*) FILTER (WHERE won), COUNT(*), COUNT(DISTINCT observer)
        FROM obs
        GROUP BY mode, trio
        HAVING COUNT(*) >= ${MIN_SAMPLE_FOR_COMP}
           AND COUNT(DISTINCT observer) >= ${MIN_DISTINCT_PLAYERS_FOR_COMP}
      `,
    ]);

    // 0 is every rank; a bracket-level row without a lobby rank belongs to none.
    const bracketOf = (r: CompsBundleRow) => (Number(r.all_ranks) === 1 ? 0 : r.bracket);
    const of = (kind: CompsBundleRow['kind'], bracket = 0) =>
      rows.filter((r) => r.kind === kind && bracketOf(r) === bracket);
    const trioRows = (rs: CompsBundleRow[]) =>
      rs.map((r) => ({ ...r, trio: r.trio ?? [], players: r.players ?? BigInt(0) }));

    return {
      team: (limit) => assembleTeamComps(of('team-total'), trioRows(of('team-trio')), limit),
      ranked: (bracket, limit) => assembleRankedComps(of('ranked-total', bracket), trioRows(of('ranked-trio', bracket)), limit),
    };
  } catch (error) {
    swallow('computeCompsBundle', error);
    return EMPTY_COMPS_BUNDLE;
  }
}

/**
 * Who beats each brawler on each Ranked map (2026-11-06), for the Bubble's
 * Counters tab when a map is chosen.
 *
 * getMapMatchups keeps the eight most extreme matchups per map, which suits a
 * map page and is far too sparse for "who beats X here". This keeps, per map
 * and per brawler, up to five counters: brawlers whose Ranked win rate
 * against it on that map is at least 50% and at least two points above their
 * own rate on the map, on 25 or more battles. Measured on Belle's Rock that
 * gives 68 of 85 brawlers three or more. One pass over the raw team rows for
 * every map, run by the precompute and stored per map, because one map alone
 * is an 11 s scan.
 */
export interface MapCounter {
  brawlerId: number;
  winRate: number;
  edge: number;
  games: number;
}

const MAP_COUNTER_MIN_GAMES = 25;
const MAP_COUNTER_MIN_EDGE = 0.02;
const MAP_COUNTER_RETURN = 5;

export async function computeMapCounters(): Promise<Map<string, Record<number, MapCounter[]>>> {
  const prisma = getPrisma();
  const out = new Map<string, Record<number, MapCounter[]>>();
  if (!prisma) return out;
  try {
    const since = windowStartUtc(COMP_WINDOW_DAYS);
    const [, rows] = await prisma.$transaction([
      prisma.$executeRaw`SET LOCAL max_parallel_workers_per_gather = 0`,
      prisma.$queryRaw<{ map_name: string; a: number; b: number; wins: bigint; decided: bigint; base_wins: bigint; base_decided: bigint }[]>`
        WITH faced AS (
          SELECT map_name, brawler_id AS a, unnest(enemy_brawler_ids) AS b, (result = 'victory')::int AS win
          FROM battle_team_samples
          WHERE battle_time >= ${since}
            AND map_name IS NOT NULL
            AND result IN ('victory', 'defeat')
            AND battle_type = ANY(${[...COMPETITIVE_BATTLE_TYPES]}::text[])
        ),
        base AS (
          SELECT map_name, a, SUM(win) AS wins, COUNT(*) AS decided FROM faced GROUP BY map_name, a
        )
        SELECT f.map_name, f.a, f.b, SUM(f.win) AS wins, COUNT(*) AS decided,
               MAX(base.wins) AS base_wins, MAX(base.decided) AS base_decided
        FROM faced f
        JOIN base ON base.map_name = f.map_name AND base.a = f.a
        GROUP BY f.map_name, f.a, f.b
        HAVING COUNT(*) >= ${MAP_COUNTER_MIN_GAMES}
      `,
    ]);
    const lists = new Map<string, Map<number, MapCounter[]>>();
    for (const row of rows) {
      const decided = Number(row.decided);
      const baseDecided = Number(row.base_decided);
      if (decided === 0 || baseDecided === 0) continue;
      const winRate = Number(row.wins) / decided;
      const edge = winRate - Number(row.base_wins) / baseDecided;
      if (winRate < 0.5 || edge < MAP_COUNTER_MIN_EDGE) continue;
      const key = mapNameKey(row.map_name);
      const byTarget = lists.get(key) ?? new Map<number, MapCounter[]>();
      const list = byTarget.get(row.b) ?? [];
      list.push({ brawlerId: row.a, winRate, edge, games: decided });
      byTarget.set(row.b, list);
      lists.set(key, byTarget);
    }
    for (const [key, byTarget] of lists) {
      const record: Record<number, MapCounter[]> = {};
      for (const [target, list] of byTarget) {
        record[target] = list.sort((x, y) => y.edge - x.edge).slice(0, MAP_COUNTER_RETURN);
      }
      out.set(key, record);
    }
    return out;
  } catch (error) {
    swallow('computeMapCounters', error);
    return out;
  }
}

export function mapCountersKey(mapName: string): string {
  return `map-counters:${mapNameKey(mapName)}`;
}

/** The precomputed counters for one map, or null when there are none yet. */
export async function getMapCounters(mapName: string): Promise<Record<number, MapCounter[]> | null> {
  return precomputed<Record<number, MapCounter[]>>(mapCountersKey(mapName));
}

/**
 * Elo per Ranked win and loss for each rank, from the last 14 days of the
 * sampler's daily readings (lib/ranked-elo, lib/aggregation recordEloStep).
 * Ranks with too few player-days are left out.
 */
async function compute_getRankedEloRates(): Promise<Record<string, EloRate>> {
  const prisma = getPrisma();
  const out: Record<string, EloRate> = {};
  if (!prisma) return out;
  try {
    const rows = await prisma.$queryRaw<{ rank: string; n: bigint; sww: number; swl: number; sll: number; swy: number; sly: number }[]>`
      SELECT rank, SUM(n) AS n, SUM(sww) AS sww, SUM(swl) AS swl, SUM(sll) AS sll, SUM(swy) AS swy, SUM(sly) AS sly
      FROM ranked_elo_rates
      WHERE day >= current_date - 14
      GROUP BY rank
    `;
    for (const r of rows) {
      const rate = solveEloRate({ n: Number(r.n), sww: Number(r.sww), swl: Number(r.swl), sll: Number(r.sll), swy: Number(r.swy), sly: Number(r.sly) });
      if (rate) out[r.rank] = rate;
    }
    return out;
  } catch (error) {
    swallow('compute_getRankedEloRates', error);
    return out;
  }
}

export const getRankedEloRates = cachedRead('ranked-elo-rates', compute_getRankedEloRates);

/**
 * One player's Ranked games over a date range, per brawler (1.40), for the
 * Bubble app's Season Wrapped card. From player_battle_daily (Ranked rows kept 180 days,
 * so a whole season), so only for players the sampler has visited.
 *
 * The days are listed (`day = ANY`) rather than given as a range: the key is
 * (day, player_tag, ...), and a range made Postgres read every player's rows
 * for the whole season, ~5.5 s, where a list is one index probe per day,
 * ~80 ms (measured 2026-11-10).
 */
export async function getPlayerSeasonStats(
  tag: string,
  from: string,
  to: string,
): Promise<{ games: number; wins: number; byBrawler: { brawlerId: number; games: number; wins: number }[] } | null> {
  const prisma = getPrisma();
  if (!prisma) return null;
  try {
    const days = seasonDays(from, to);
    if (days.length === 0) return null;
    const rows = await prisma.$queryRaw<{ brawler_id: number; games: bigint; wins: bigint }[]>`
      SELECT brawler_id, SUM(competitive_decided) AS games, SUM(competitive_wins) AS wins
      FROM player_battle_daily
      WHERE day = ANY(${days}::date[]) AND player_tag = ${tag}
      GROUP BY brawler_id
    `;
    const byBrawler = rows
      .map((r) => ({ brawlerId: r.brawler_id, games: Number(r.games), wins: Number(r.wins) }))
      .filter((r) => r.games > 0)
      .sort((a, b) => b.wins - a.wins || b.games - a.games);
    const games = byBrawler.reduce((n, r) => n + r.games, 0);
    if (games === 0) return null;
    return { games, wins: byBrawler.reduce((n, r) => n + r.wins, 0), byBrawler };
  } catch (error) {
    swallow('getPlayerSeasonStats', error);
    return null;
  }
}

/**
 * The highest Ranked elo read for a player inside a season window (1.42,
 * "this season vs last season"): the daily profile reads in
 * player_trophy_points, kept 120 days. Null when the sampler never read them.
 */
export async function getPlayerPeakElo(tag: string, from: string, to: string): Promise<number | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  try {
    const rows = await prisma.$queryRaw<{ peak: number | null }[]>`
      SELECT MAX(ranked_elo) AS peak FROM player_trophy_points
      WHERE player_tag = ${tag} AND recorded_on >= ${from}::date AND recorded_on < ${to}::date AND ranked_elo IS NOT NULL
    `;
    const peak = rows[0]?.peak;
    return peak === null || peak === undefined ? null : Number(peak);
  } catch (error) {
    swallow('getPlayerPeakElo', error);
    return null;
  }
}

/**
 * A player's daily Ranked elo readings inside a season window (1.42, the
 * app's season graph), oldest first. Only players the sampler reads daily.
 */
export async function getPlayerEloSeries(tag: string, from: string, to: string): Promise<{ day: string; elo: number }[]> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return [];
  try {
    const rows = await prisma.$queryRaw<{ day: string; elo: number }[]>`
      SELECT recorded_on::text AS day, ranked_elo AS elo FROM player_trophy_points
      WHERE player_tag = ${tag} AND recorded_on >= ${from}::date AND recorded_on < ${to}::date AND ranked_elo IS NOT NULL
      ORDER BY recorded_on
    `;
    return rows.map((r) => ({ day: r.day, elo: Number(r.elo) }));
  } catch (error) {
    swallow('getPlayerEloSeries', error);
    return [];
  }
}

export interface SquadSeasonRow {
  /** Ranked games decided this season, and the wins among them. */
  games: number;
  wins: number;
  /** Games that carry kills and deaths (the log has them since November), and their sums. */
  fought: number;
  kills: number;
  deaths: number;
  /** 2026-12-10, of the same games: Star Player, no deaths, damage, healing and time played. */
  stars: number;
  deathless: number;
  damage: number;
  healing: number;
  seconds: number;
}

/**
 * Each friend's Ranked season for the Bubble app's Squad tab (2026-12-09,
 * owner: "on squad, i want to see whole season not just this week"): games,
 * wins, kills and deaths since the season began, for the players the sampler
 * follows. The app adds what it kept itself and shows the larger.
 *
 * A list of days, not a range: both primary keys lead with the day, and
 * `day = ANY(...) AND player_tag = ANY(...)` is a set of index lookups
 * (~0.25 s for six players, measured 2026-12-09) where `day >= x` walked every
 * player's rows for those days (8 s).
 */
export async function getSquadSeason(tags: string[], from: string, to: string): Promise<Map<string, SquadSeasonRow>> {
  const out = new Map<string, SquadSeasonRow>();
  const prisma = getPrisma();
  const wanted = tags.filter((t) => !isOptedOut(t));
  if (!prisma || wanted.length === 0) return out;
  try {
    const days = seasonDays(from, to);
    if (days.length === 0) return out;
    const [games, combat] = await Promise.all([
      prisma.$queryRaw<{ player_tag: string; games: bigint; wins: bigint }[]>`
        SELECT player_tag, SUM(competitive_decided) AS games, SUM(competitive_wins) AS wins
        FROM player_battle_daily
        WHERE day = ANY(${days}::date[]) AND player_tag = ANY(${wanted})
        GROUP BY player_tag
      `,
      prisma.$queryRaw<{ player_tag: string; games: bigint; kills: bigint; deaths: bigint; stars: bigint; deathless: bigint; damage: bigint; healing: bigint; seconds: bigint }[]>`
        SELECT player_tag, SUM(games) AS games, SUM(kills) AS kills, SUM(deaths) AS deaths, SUM(stars) AS stars,
               SUM(deathless) AS deathless, SUM(damage::bigint) AS damage, SUM(healing::bigint) AS healing, SUM(seconds) AS seconds
        FROM player_ranked_combat_daily
        WHERE day = ANY(${days}::date[]) AND player_tag = ANY(${wanted})
        GROUP BY player_tag
      `,
    ]);
    for (const r of games) {
      if (Number(r.games) > 0) out.set(r.player_tag, { games: Number(r.games), wins: Number(r.wins), fought: 0, kills: 0, deaths: 0, stars: 0, deathless: 0, damage: 0, healing: 0, seconds: 0 });
    }
    for (const r of combat) {
      const row = out.get(r.player_tag);
      if (row) {
        Object.assign(row, {
          fought: Number(r.games),
          kills: Number(r.kills),
          deaths: Number(r.deaths),
          stars: Number(r.stars),
          deathless: Number(r.deathless),
          damage: Number(r.damage),
          healing: Number(r.healing),
          seconds: Number(r.seconds),
        });
      }
    }
  } catch (error) {
    swallow('getSquadSeason', error);
  }
  return out;
}

/**
 * One player's Ranked games as the sampler kept them, newest first, for the
 * Bubble app's Battle History (2026-12-10). Raw rows live about two weeks. The
 * battle_type list is written out so the partial index on (player_tag,
 * battle_time) is used; 60 rows measured at 13 ms.
 */
export async function getStoredBattles(tag: string, limit: number): Promise<BattleGame[]> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return [];
  try {
    const rows = await prisma.$queryRaw<
      {
        battle_key: string;
        brawler_id: number;
        result: string;
        mode: string;
        map_name: string | null;
        ally_brawler_ids: number[] | null;
        enemy_brawler_ids: number[] | null;
        ban_ids: number[] | null;
        lineup_stats: number[] | null;
        lobby_rank: number | null;
      }[]
    >`
      SELECT t.battle_key, t.brawler_id, t.result, t.mode, t.map_name, t.ally_brawler_ids, t.enemy_brawler_ids, t.ban_ids, t.lineup_stats, s.lobby_rank
      FROM (
        SELECT * FROM battle_team_samples
        WHERE player_tag = ${tag} AND battle_type IN ('soloRanked', 'teamRanked')
        ORDER BY battle_time DESC
        LIMIT ${limit}
      ) t
      LEFT JOIN battle_samples s ON s.battle_key = t.battle_key
    `;
    return rows
      .map((r) =>
        battleFromStored({
          battleKey: r.battle_key,
          brawlerId: r.brawler_id,
          result: r.result,
          mode: r.mode,
          mapName: r.map_name,
          allies: r.ally_brawler_ids ?? [],
          enemies: r.enemy_brawler_ids ?? [],
          bans: r.ban_ids,
          lineup: r.lineup_stats,
          lobbyRank: r.lobby_rank,
        }),
      )
      .filter((g): g is BattleGame => g !== null);
  } catch (error) {
    swallow('getStoredBattles', error);
    return [];
  }
}

/** Days from `from` up to today or the exclusive `to`, whichever is first. */
function seasonDays(from: string, to: string): string[] {
  const today = new Date().toISOString().slice(0, 10);
  const last = dayBefore(to) < today ? dayBefore(to) : today;
  return last < from ? [] : dayRange(from, last);
}

export interface PlayerRankedSeasonData {
  /** Season totals per day and brawler (Ranked games only). */
  rows: { day: string; brawlerId: number; games: number; wins: number }[];
  /** First season day the sampler saw this account play anything at all. */
  firstSeen: string | null;
  /** Single Ranked games kept raw (about two weeks), newest first. */
  games: RankedGame[];
  /** Daily elo readings from profile views this season. */
  elo: { day: string; elo: number }[];
  /** Kills, deaths and damage per day and brawler, since 2026-11-25. */
  combat: CombatDay[];
  /** Whether the account is in the sampling pool. */
  sampled: boolean;
}

/**
 * Everything the profile's Ranked tab reads for one player (2026-11-10).
 *
 * Four small reads, one after another so the page keeps to one connection:
 * the day totals by listed days (see getPlayerSeasonStats), the raw games
 * through the partial index on battle_team_samples (player_tag, battle_time)
 * for Ranked rows, the elo readings by their (player_tag, recorded_on) key,
 * and the pool row by its key. Measured well under 100 ms together.
 */
export async function getPlayerRankedSeason(tag: string, from: string, to: string): Promise<PlayerRankedSeasonData | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  try {
    const days = seasonDays(from, to);
    if (days.length === 0) return null;
    const daily = await prisma.$queryRaw<{ day: string; brawler_id: number; battles: number; games: number; wins: number }[]>`
      SELECT day::text AS day, brawler_id, battles, competitive_decided AS games, competitive_wins AS wins
      FROM player_battle_daily
      WHERE day = ANY(${days}::date[]) AND player_tag = ${tag}
    `;
    // Raw rows are kept about two weeks; never earlier than the season.
    const since = new Date(Math.max(Date.parse(`${from}T00:00:00Z`), Date.now() - 20 * 86_400_000));
    // ...nor later: a season that is over must not take the next one's games.
    const until = new Date(`${to}T00:00:00Z`);
    // The battle_type list is written out, not passed in: Postgres only uses
    // a partial index when it can see the query asks for the same rows.
    const raw = await prisma.$queryRaw<{
      battle_time: Date;
      brawler_id: number;
      result: string;
      mode: string;
      map_name: string | null;
      ally_brawler_ids: number[];
      enemy_brawler_ids: number[];
      lineup_stats: number[] | null;
    }[]>`
      SELECT battle_time, brawler_id, result, mode, map_name, ally_brawler_ids, enemy_brawler_ids, lineup_stats
      FROM battle_team_samples
      WHERE player_tag = ${tag}
        AND battle_type IN ('soloRanked', 'teamRanked')
        AND battle_time >= ${since}
        AND battle_time < ${until}
        AND result IN ('victory', 'defeat')
      ORDER BY battle_time DESC
      LIMIT 2000
    `;
    const elo = await prisma.$queryRaw<{ day: string; elo: number }[]>`
      SELECT recorded_on::text AS day, ranked_elo AS elo
      FROM player_trophy_points
      WHERE player_tag = ${tag} AND recorded_on >= ${from}::date AND ranked_elo IS NOT NULL
      ORDER BY recorded_on
    `;
    const combat = await prisma.$queryRaw<{ day: string; brawler_id: number; games: number; kills: number; deaths: number; deathless: number; stars: number; damage: number; healing: number; seconds: number }[]>`
      SELECT day::text AS day, brawler_id, games, kills, deaths, deathless, stars, damage, healing, seconds
      FROM player_ranked_combat_daily
      WHERE day = ANY(${days}::date[]) AND player_tag = ${tag}
    `.catch(() => []);
    const member = await prisma.sampledPlayer.findUnique({ where: { tag }, select: { tag: true } });

    const seen = daily.filter((r) => Number(r.battles) > 0).map((r) => r.day).sort();
    return {
      rows: daily
        .filter((r) => Number(r.games) > 0)
        .map((r) => ({ day: r.day, brawlerId: r.brawler_id, games: Number(r.games), wins: Number(r.wins) })),
      firstSeen: seen[0] ?? null,
      games: raw.map((r) => ({
        time: r.battle_time.getTime(),
        brawlerId: r.brawler_id,
        win: r.result === 'victory',
        mode: r.mode,
        map: r.map_name,
        allies: r.ally_brawler_ids ?? [],
        enemies: r.enemy_brawler_ids ?? [],
        combat: combatFromStored(r.brawler_id, r.lineup_stats),
      })),
      elo: elo.map((r) => ({ day: r.day, elo: Number(r.elo) })),
      combat: combat.map((r) => ({
        day: r.day,
        brawlerId: r.brawler_id,
        games: Number(r.games),
        kills: Number(r.kills),
        deaths: Number(r.deaths),
        deathless: Number(r.deathless),
        stars: Number(r.stars),
        damage: Number(r.damage),
        healing: Number(r.healing),
        seconds: Number(r.seconds),
      })),
      sampled: member !== null,
    };
  } catch (error) {
    swallow('getPlayerRankedSeason', error);
    return null;
  }
}

/** One day of one player's battles with one brawler (player_battle_daily). */
export interface PlayerActivityRow {
  day: string;
  brawlerId: number;
  /** Every battle, Showdown included. */
  battles: number;
  /** Wins and decided (win or loss) battles; Showdown places count in neither. */
  wins: number;
  decided: number;
  rankedBattles: number;
  rankedWins: number;
  rankedDecided: number;
}

/**
 * The last `days` days of one player's battles, per day and brawler, for the
 * profile's 30-day panels (2026-11-10). Days listed, like
 * getPlayerRankedSeason, so it is one index probe per day. Null without a
 * database or for an opted-out tag; empty for a player the sampler has not
 * visited in that time.
 */
export async function getPlayerActivity(tag: string, days = 30): Promise<PlayerActivityRow[] | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  try {
    const today = new Date().toISOString().slice(0, 10);
    const from = new Date(Date.now() - (days - 1) * 86_400_000).toISOString().slice(0, 10);
    const list = dayRange(from, today);
    const rows = await prisma.$queryRaw<{
      day: string;
      brawler_id: number;
      battles: number;
      wins: number;
      decided: number;
      competitive_battles: number;
      competitive_wins: number;
      competitive_decided: number;
    }[]>`
      SELECT day::text AS day, brawler_id, battles, wins, decided,
             competitive_battles, competitive_wins, competitive_decided
      FROM player_battle_daily
      WHERE day = ANY(${list}::date[]) AND player_tag = ${tag}
    `;
    return rows.map((r) => ({
      day: r.day,
      brawlerId: r.brawler_id,
      battles: Number(r.battles),
      wins: Number(r.wins),
      decided: Number(r.decided),
      rankedBattles: Number(r.competitive_battles),
      rankedWins: Number(r.competitive_wins),
      rankedDecided: Number(r.competitive_decided),
    }));
  } catch (error) {
    swallow('getPlayerActivity', error);
    return null;
  }
}

/** One trophy-ladder game from the player's side (battle_samples). */
export interface TrophyGameRow {
  time: number;
  brawlerId: number;
  /** 'victory' | 'defeat' | 'draw', or null in Showdown. */
  result: string | null;
  /** Showdown place, else null. */
  rank: number | null;
  mode: string;
  map: string | null;
  trophyChange: number | null;
}

/**
 * One player's trophy games kept raw (about two weeks), newest first, for the
 * profile's Trophies tab (2026-11-11). Through the partial index on
 * battle_samples (player_tag, battle_time) WHERE battle_type = 'ranked'; the
 * type is written out so Postgres can use it.
 */
export async function getPlayerTrophyGames(tag: string, days = 20): Promise<TrophyGameRow[] | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  try {
    const since = new Date(Date.now() - days * 86_400_000);
    const rows = await prisma.$queryRaw<{
      battle_time: Date;
      brawler_id: number;
      result: string | null;
      rank: number | null;
      mode: string;
      map_name: string | null;
      trophy_change: number | null;
    }[]>`
      SELECT battle_time, brawler_id, result, rank, mode, map_name, trophy_change
      FROM battle_samples
      WHERE player_tag = ${tag}
        AND battle_type = 'ranked'
        AND battle_time >= ${since}
      ORDER BY battle_time DESC
      LIMIT 3000
    `;
    return rows.map((r) => ({
      time: r.battle_time.getTime(),
      brawlerId: r.brawler_id,
      result: r.result,
      rank: r.rank,
      mode: r.mode,
      map: r.map_name,
      trophyChange: r.trophy_change,
    }));
  } catch (error) {
    swallow('getPlayerTrophyGames', error);
    return null;
  }
}

const cachedRankedComps = cachedRead('ranked-comps', compute_getRankedComps);

/** Ranked trios, all ranks or one: the precomputed row, else computed live. */
export async function getRankedComps(limit = 8, bracket?: number): Promise<RankedComps> {
  return (await precomputed<RankedComps>(rankedCompsKey(limit, bracket))) ?? cachedRankedComps(limit, bracket);
}

export function rankedCompsKey(limit: number, bracket?: number): string {
  return `ranked-comps:${limit}:${bracket ?? 0}`;
}

/* -------------------------------------------------------------- precomputed */

/**
 * How old a precomputed row may be before the live computation is used.
 *
 * A day, not three hours (2026-10-23). These numbers move by fractions of a
 * percent an hour, and the live computation is exactly what takes the box
 * down under load: when the precompute fell behind, every page computed them
 * at once and the site stopped answering. A stale row is a cosmetic problem;
 * computing live under load is an outage.
 */
const PRECOMPUTED_MAX_AGE_MS = 7 * 24 * 3600_000;
/*
 * A week since 2026-11-10. At a day, the comps job (which had grown past the
 * 300 s transaction limit and had been storing nothing since the 9th) let
 * its rows age out at 12:53, and from then every /comps and Bubble panel
 * render, and every deploy build, ran the 5-10 minute comps query live: the
 * box sat at load 12-17 and two builds failed. Serving a day-old comp list
 * costs nothing; recomputing it per visitor costs the site. Rows older than
 * a day are still served, with a warning in the log, so a job that keeps
 * failing is visible without taking pages down.
 */
const PRECOMPUTED_STALE_WARN_MS = 24 * 3600_000;
const warnedStale = new Set<string>();

/**
 * A read computed after the last sampler run (scripts/precompute.ts), or null
 * when there is none, it is too old, or the table cannot be read -- in which
 * case the caller computes live, exactly as it did before 2026-10-13.
 */
export async function precomputed<T>(key: string): Promise<T | null> {
  const prisma = getPrisma();
  if (!prisma) return null;
  try {
    const row = await prisma.precomputedRead.findUnique({ where: { key } });
    if (!row) return null;
    const age = Date.now() - row.computedAt.getTime();
    if (age > PRECOMPUTED_MAX_AGE_MS) return null;
    if (age > PRECOMPUTED_STALE_WARN_MS && !warnedStale.has(key)) {
      warnedStale.add(key);
      console.warn(`[stats] precomputed ${key} is ${Math.round(age / 3600_000)} h old; serving it rather than computing live`);
    }
    return row.value as T;
  } catch {
    return null;
  }
}

/** Map-pick depths that are precomputed: the rank pages' 60, the Bubble's 20. */
const PRECOMPUTED_MAP_DEPTHS = [20, 60];

const BRACKET_IDS = [1, 2, 3, 4];

/**
 * The computations the precompute job runs, keyed as `precomputed` reads them.
 * A function rather than a list: the per-rank lists cover every Ranked mode
 * with data, which is only known at run time.
 */
export async function precomputeJobs(): Promise<{ key: string; run: () => Promise<unknown>; keepEmpty?: boolean }[]> {
  const modes = (await computeFilterableModes(30, 150, 'ranked').catch(() => [])).map((m) => m.mode);
  // Every comps list from one pass, built by whichever job asks first.
  let bundle: Promise<CompsBundle> | undefined;
  const comps = () => (bundle ??= computeCompsBundle());
  // Per-map counters from one pass, stored per Ranked map (the Bubble reads one map at a time).
  let mapCounterBundle: Promise<Map<string, Record<number, MapCounter[]>>> | undefined;
  const mapCounters = () => (mapCounterBundle ??= computeMapCounters());
  const rankedMapNames = await getRankedMapPicks(60, RANKED_MAP_WINDOW_DAYS)
    .then((maps) => [...new Set(maps.map((m) => m.mapName))])
    .catch(() => [] as string[]);
  return [
    { key: 'team-comps:12', run: async () => (await comps()).team(12) },
    { key: 'indexable-pairs', run: computeStickyIndexablePairs },
    { key: 'account-value-dist', run: computeAccountValueDistribution },
    // The Player Card's scale (Bubble 2.0). Imported here: that module reads this one.
    { key: 'player-rating-scale', run: async () => (await import('@/lib/player-rating-data')).computeRatingScale() },
    { key: 'brawler-buffies:7', run: () => computeAllBrawlerBuffies(7) },
    { key: 'brawler-ability-choices:21', run: () => computeAllBrawlerAbilityChoices(21) },
    { key: 'upgrade-worth:21', run: computeAllUpgradeWorth },
    ...[8, 30].map((limit) => ({ key: rankedCompsKey(limit), run: async () => (await comps()).ranked(0, limit) })),
    ...BRACKET_IDS.map((b) => ({ key: rankedCompsKey(8, b), run: async () => (await comps()).ranked(b, 8) })),
    // A rank too thin to list is stored as 'none', so the page shows every
    // rank straight away instead of recomputing the same null each time.
    ...BRACKET_IDS.flatMap((b) =>
      [undefined, ...modes].map((mode) => ({
        key: bracketRosterKey(b, mode),
        run: async () => (await compute_getBracketRoster(b, mode)) ?? 'none',
        keepEmpty: true,
      })),
    ),
    ...rankedMapNames.map((mapName) => ({
      key: mapCountersKey(mapName),
      run: async () => (await mapCounters()).get(mapNameKey(mapName)) ?? {},
    })),
    ...BRACKET_IDS.flatMap((b) =>
      PRECOMPUTED_MAP_DEPTHS.map((depth) => ({
        key: `bracket-map-picks:${b}:${depth}`,
        run: () => computeBracketMapPicks(b, depth, RANKED_MAP_WINDOW_DAYS),
      })),
    ),
  ];
}

/** Letters and digits only, lowercased: "Belle's Rock" and "Belles Rock" agree. */
export function mapNameKey(name: string): string {
  return name.toLowerCase().replace(/[^a-z0-9]/g, '');
}

/**
 * The map's name as the battle data spells it, from the name a page uses.
 *
 * The map catalogue and the game's battle log do not always agree on
 * punctuation -- the catalogue's "Belles Rock" is "Belle's Rock" in every
 * battle -- and the per-map reads match names exactly. So the busiest Ranked
 * map on 2026-10-09 (27,814 battles in two weeks) had a page saying it had
 * "too few sampled battles to rank on its own". This resolves the page's name
 * to the data's spelling for the mode, ignoring case and punctuation, and
 * returns the name unchanged when nothing matches.
 */
async function compute_resolveDataMapName(mode: string, name: string): Promise<string> {
  const prisma = getPrisma();
  if (!prisma) return name;
  try {
    const rows = await prisma.$queryRaw<{ map_name: string }[]>`
      SELECT DISTINCT map_name FROM battle_daily_stats
      WHERE mode = ${mode} AND map_name IS NOT NULL
        AND day >= ${windowStartUtc(60)}
    `;
    const key = mapNameKey(name);
    return rows.find((r) => mapNameKey(r.map_name) === key)?.map_name ?? name;
  } catch (error) {
    swallow('compute_resolveDataMapName', error);
    return name;
  }
}

export const resolveDataMapName = cachedRead('data-map-name', compute_resolveDataMapName);

/** A brawler's record on one ladder map, against that map's own average. */
export interface MapForm {
  brawlerId: number;
  battles: number;
  winRate: number;
  /** 0.5 is the map's average, so maps with different pools stay comparable. */
  adjusted: number;
}

/**
 * `normalizeWinRate` with the prior spelled out, for consumers whose sample
 * size is nothing like a brawler's season-long record.
 */
function shrinkToward(
  winRate: number,
  baseline: number,
  sampleSize: number,
  prior: number,
): number {
  const shrunk = (winRate * sampleSize + baseline * prior) / (sampleSize + prior);
  return Math.min(1, Math.max(0, shrunk - baseline + 0.5));
}

/**
 * Below this a map-and-brawler cell is not kept at all.
 *
 * Thirty rather than fifty, because the prior below is what protects quality
 * now and the floor was costing coverage that consumers need. Measured: a
 * player losing 25 straight games on Frank had exactly one of his six maps
 * represented at fifty, so "was this the wrong pick here" could not be answered
 * for five of them — not because the answer was no, but because the cell had
 * been discarded.
 *
 * Safe because MAP_FORM_PRIOR pulls a thirty-battle cell most of the way back
 * to its map's average: it can no longer reach the extremes that made a
 * fifty-battle floor necessary when the prior was 50.
 */
const MIN_SAMPLE_FOR_MAP_FORM = 30;

/**
 * Shrinkage for a map cell, in pseudo-battles. Deliberately three times the
 * roster-wide `PRIOR_BATTLES`.
 *
 * A map cell is a much smaller sample than a brawler's overall record, and the
 * consumer picks the *maximum* of a few dozen of them — which is the same
 * selection-on-noise problem the comps hit. Measured over 14 days: cells with
 * 30-60 battles reach a 100.0% win rate, and at k=50 one of those surfaced as
 * the headline recommendation at "97.9% win rate here", which is not a finding.
 *
 * At k=150 a 47-battle cell at 97.9% lands near +7.6 points while a 201-battle
 * cell at 80.6% lands near +8.4, so weight of evidence decides the order rather
 * than luck. The floor above then only has to exclude the very smallest cells
 * instead of carrying the whole burden — at a floor of 100 the live rotation
 * produced two usable options, which is not a section.
 */
const MAP_FORM_PRIOR = 150;

/**
 * Every brawler's form on every ladder map, keyed by map name.
 *
 * Ladder rather than Ranked, deliberately: this exists to answer "what should I
 * press play with to gain trophies", and trophies are a ladder currency. It is
 * also the larger sample by some distance — 103 maps and 442k decided battles
 * in the last week against 28 maps in Ranked.
 *
 * Measured against each map's own baseline. Maps do not share a win rate: a
 * mode where the sampled pool wins 62% and one where it wins 68% would rank
 * their brawlers against each other rather than against their own map, and the
 * ranking would mostly reproduce the mode list.
 *
 * Computed for all maps at once and cached, because the caller wants roughly
 * fifteen of them — one per live rotation slot — and fifteen separate scans of
 * the roll-up would cost far more than one.
 */
async function compute_getLadderMapForm(
  windowDays = 14,
): Promise<[string, MapForm[]][]> {
  const prisma = getPrisma();
  const out = new Map<string, MapForm[]>();
  if (!prisma) return [];

  try {
    const rows = await prisma.$queryRaw<
      { map_name: string; brawler_id: number; wins: bigint; decided: bigint }[]
    >`
      SELECT map_name, brawler_id,
        COALESCE(SUM(battles) FILTER (WHERE result = 'victory'), 0) AS wins,
        SUM(battles) AS decided
      FROM battle_daily_stats
      WHERE battle_type = 'ranked'
        AND day >= ${windowStartUtc(windowDays)}
        AND map_name IS NOT NULL
        AND result IN ('victory', 'defeat')
      GROUP BY map_name, brawler_id
      HAVING SUM(battles) >= ${MIN_SAMPLE_FOR_MAP_FORM}
    `;

    const totals = new Map<string, { wins: number; decided: number }>();
    for (const row of rows) {
      const t = totals.get(row.map_name) ?? { wins: 0, decided: 0 };
      t.wins += Number(row.wins);
      t.decided += Number(row.decided);
      totals.set(row.map_name, t);
    }

    for (const row of rows) {
      const total = totals.get(row.map_name);
      if (!total || total.decided === 0) continue;

      const battles = Number(row.decided);
      const winRate = Number(row.wins) / battles;
      const list = out.get(row.map_name) ?? [];
      list.push({
        brawlerId: row.brawler_id,
        battles,
        winRate,
        adjusted: shrinkToward(winRate, total.wins / total.decided, battles, MAP_FORM_PRIOR),
      });
      out.set(row.map_name, list);
    }

    for (const [map, list] of out) {
      out.set(map, list.sort((a, b) => b.adjusted - a.adjusted));
    }
    return [...out];
  } catch (error) {
    swallow('compute_getLadderMapForm', error);
    return [...out];
  }
}

/**
 * The newest sampled day per (mode, map), for the sitemap's `lastmod`.
 *
 * Every URL used to carry the build timestamp, which told Google that all
 * 1,177 pages changed on every deploy. Google documents that it ignores
 * `lastmod` once it proves unreliable — and it was the one signal that could
 * have told it which of the ~800 URLs it had discovered but never fetched were
 * worth the visit. A map that left rotation months ago has not changed since
 * its last battle; a map in this week's Ranked pool changed today. This is
 * that distinction, from the roll-up the map pages themselves read.
 *
 * Entries rather than a Map, keyed `mode\u0000mapName`: see `compute_getMapMatchups`.
 */
async function compute_getNewestDayByMap(): Promise<[string, string][]> {
  const prisma = getPrisma();
  if (!prisma) return [];
  try {
    const rows = await prisma.$queryRaw<{ mode: string; map_name: string | null; day: Date }[]>`
      SELECT mode, map_name, MAX(day) AS day
      FROM battle_daily_stats
      WHERE map_name IS NOT NULL
      GROUP BY mode, map_name
    `;
    return rows.map((r) => [`${r.mode}\u0000${r.map_name}`, r.day.toISOString().slice(0, 10)]);
  } catch (error) {
    swallow('compute_getNewestDayByMap', error);
    return [];
  }
}

const cachedNewestDayByMap = cachedRead('newest-day-by-map', compute_getNewestDayByMap);

/** `mode\u0000mapName` -> ISO day of the newest sampled battle on that map. */
export async function getNewestDayByMap(): Promise<Map<string, string>> {
  return new Map(await cachedNewestDayByMap());
}

const cachedMapMatchups = cachedRead('map-matchups', compute_getMapMatchups);

/*
 * The draft helper's two reads, which between them were the most expensive
 * thing the site did. Keyed on side and window only — never on the lineup, which
 * is what keeps the key space at two entries instead of unbounded. See
 * `compute_pairingMatrix`.
 */
const cachedPairingMatrix = cachedRead('pairing-matrix', compute_pairingMatrix);
/**
 * Minimum battles a player needs with a brawler, and without it, to be counted.
 *
 * Both sides are needed because the estimator is a difference: a player with
 * one battle on the brawler contributes noise, and one with four battles in
 * total has no personal baseline to compare against.
 *
 * Set low on purpose, and safe to set low because `EDGE_PRIOR_PLAYERS` below
 * does the real work. Strict floors looked prudent and were the opposite:
 * measured 2026-09-24, a floor of five battles and forty players covered 23
 * brawlers out of a hundred-odd — and, because clearing a player floor is
 * mostly a matter of being popular, it corrected exactly the brawlers that
 * pick rate already rewards while leaving the rest alone. A systematic
 * difference in method between popular and unpopular brawlers is worse than
 * a noisier estimate on both.
 *
 * Shrinkage turns coverage into a gradient instead of a cliff. A brawler
 * carried by twenty players keeps an eighth of its edge; one carried by two
 * thousand keeps almost all of it. Nothing has to be excluded to stop a thin
 * estimate shouting.
 */
const EDGE_MIN_WITH = 3;
const EDGE_MIN_WITHOUT = 20;

/** Below this many contributing players the average is describing a handful. */
const EDGE_MIN_PLAYERS = 20;

/**
 * How strongly the edge is pulled toward zero, in pseudo-players.
 *
 * Same idea as `PRIOR_BATTLES` and for the same reason: a brawler carried by
 * forty players should not outrank one carried by four thousand on the
 * strength of a good week.
 */
const EDGE_PRIOR_PLAYERS = 150;

/** A brawler's skill-controlled strength, in win-rate points. */
export interface SkillEdge {
  brawlerId: number;
  /** Mean of (this player's rate with it − their own rate without it), x100. */
  edge: number;
  /** Players behind it. */
  players: number;
}

/**
 * Win rate with a brawler, minus the same player's win rate without it.
 *
 * The plain win rate answers "did the side holding this brawler win", which is
 * not the same question as "is this brawler good". Strong players gravitate
 * toward particular brawlers and carry their results with them; the mode
 * baseline corrects for *where* a brawler is played, and nothing corrected for
 * *who* was holding it.
 *
 * Comparing each player against themselves removes player skill exactly, which
 * makes this the closest thing available to an unbiased strength signal.
 * Measured 2026-09-24 it tracked the published adjusted win rate at r = +0.77
 * — close enough to confirm both are measuring strength, far enough apart to
 * matter: Bibi ranked 96th on adjusted win rate and 16th here, because she is
 * played mostly by weaker accounts and their results were being read as hers.
 *
 * It has its own bias, in the opposite direction, and that is why it corrects
 * the published rate rather than replacing it. A player's "without" rate spans
 * every mode they play, so a showdown specialist is compared against their own
 * Brawl Ball games. The two estimators are wrong about different things, which
 * is the whole reason for averaging them — see `metaScore`.
 */
async function compute_getSkillEdge(format: TierFormat): Promise<[number, SkillEdge][]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const since = windowStartUtc(7);
    // Competitive columns for Ranked, all-battle columns for the ladder list.
    // Written by the roll-up since 2026-09-24; older days carry zeros, which
    // the floors below exclude on their own.
    const rows =
      format === 'ranked'
        ? await prisma.$queryRaw<{ brawler_id: number; edge: number; players: bigint }[]>`
            WITH p AS (
              SELECT player_tag, brawler_id,
                     SUM(competitive_wins) AS w, SUM(competitive_decided) AS d
              FROM player_battle_daily WHERE day >= ${since}
              GROUP BY 1, 2
            ), tot AS (
              SELECT player_tag, SUM(w) AS pw, SUM(d) AS pd FROM p GROUP BY 1
            )
            SELECT p.brawler_id,
                   SUM(p.d * (p.w::numeric / p.d
                       - (tot.pw - p.w)::numeric / (tot.pd - p.d))) / SUM(p.d) * 100 AS edge,
                   COUNT(*) AS players
            FROM p JOIN tot USING (player_tag)
            WHERE p.d >= ${EDGE_MIN_WITH} AND tot.pd - p.d >= ${EDGE_MIN_WITHOUT}
            GROUP BY p.brawler_id
            HAVING COUNT(*) >= ${EDGE_MIN_PLAYERS}
          `
        : await prisma.$queryRaw<{ brawler_id: number; edge: number; players: bigint }[]>`
            WITH p AS (
              SELECT player_tag, brawler_id, SUM(wins) AS w, SUM(decided) AS d
              FROM player_battle_daily WHERE day >= ${since}
              GROUP BY 1, 2
            ), tot AS (
              SELECT player_tag, SUM(w) AS pw, SUM(d) AS pd FROM p GROUP BY 1
            )
            SELECT p.brawler_id,
                   SUM(p.d * (p.w::numeric / p.d
                       - (tot.pw - p.w)::numeric / (tot.pd - p.d))) / SUM(p.d) * 100 AS edge,
                   COUNT(*) AS players
            FROM p JOIN tot USING (player_tag)
            WHERE p.d >= ${EDGE_MIN_WITH} AND tot.pd - p.d >= ${EDGE_MIN_WITHOUT}
            GROUP BY p.brawler_id
            HAVING COUNT(*) >= ${EDGE_MIN_PLAYERS}
          `;

    return rows.map((r) => {
      const players = Number(r.players);
      // Shrunk toward zero by player count, not battle count: the unit of
      // evidence here is a player who tried the brawler, and one obsessive
      // account with a thousand battles is one opinion.
      const shrunk = (Number(r.edge) * players) / (players + EDGE_PRIOR_PLAYERS);
      return [r.brawler_id, { brawlerId: r.brawler_id, edge: shrunk, players }];
    });
  } catch (error) {
    swallow('compute_getSkillEdge', error);
    return [];
  }
}

const cachedSkillEdge = cachedRead('skill-edge', compute_getSkillEdge);

/** Keyed by brawler id. Empty when the split columns have no data yet. */
export async function getSkillEdge(format: TierFormat = 'ranked'): Promise<Map<number, SkillEdge>> {
  return new Map(await cachedSkillEdge(format));
}

const cachedOverallWinRates = cachedRead('overall-win-rates', compute_overallWinRates);

/** Keyed by map name. See compute_getMapMatchups for why the cache holds entries. */
export async function getMapMatchups(): Promise<Map<string, MapMatchup[]>> {
  return new Map(await cachedMapMatchups());
}
/** A brawler's adjusted win rate on each side of a date. */
export interface PatchSplit {
  brawlerId: number;
  before: number | null;
  after: number | null;
  /** Snapshots behind each side, so a thin "after" can say so. */
  daysBefore: number;
  daysAfter: number;
}

/**
 * Every brawler's form before and after a date, from the daily snapshots.
 *
 * Split on the update's own publication date, which is the only boundary that
 * means anything: a balance change lands with the patch, so a window that
 * straddles it averages the two metas together and reports that nothing moved.
 *
 * Adjusted rather than raw on both sides. Each snapshot carries the baseline it
 * was computed under, and the sampled cohort's average drifts week to week — a
 * fortnight where the pool skews stronger lifts every brawler at once, which
 * would read as "the patch buffed everything".
 *
 * Returns entries; see compute_getMapMatchups for why nothing cached is a Map.
 */
async function compute_getPatchSplit(patchDate: string): Promise<[number, PatchSplit][]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.$queryRaw<
      {
        brawler_id: number;
        side: string;
        adjusted: number | null;
        days: bigint;
      }[]
    >`
      SELECT brawler_id,
        CASE WHEN snapshot_date < ${patchDate}::date THEN 'before' ELSE 'after' END AS side,
        AVG(win_rate - baseline_win_rate + 0.5) AS adjusted,
        COUNT(DISTINCT snapshot_date) AS days
      FROM brawler_stats
      WHERE win_rate IS NOT NULL
        AND baseline_win_rate IS NOT NULL
        AND decided_sample_size >= ${MIN_SAMPLE_FOR_TIER}
      GROUP BY brawler_id, side
    `;

    const byId = new Map<number, PatchSplit>();
    for (const row of rows) {
      const entry = byId.get(row.brawler_id) ?? {
        brawlerId: row.brawler_id,
        before: null,
        after: null,
        daysBefore: 0,
        daysAfter: 0,
      };
      if (row.side === 'before') {
        entry.before = row.adjusted;
        entry.daysBefore = Number(row.days);
      } else {
        entry.after = row.adjusted;
        entry.daysAfter = Number(row.days);
      }
      byId.set(row.brawler_id, entry);
    }
    return [...byId];
  } catch (error) {
    swallow('compute_getPatchSplit', error);
    return [];
  }
}

/**
 * Yesterday's discoveries, written down because they cannot be recovered.
 *
 * `getDailyDiscoveries` reads a live rotation, a moving seven-day meta window
 * and fourteen days of battles. Ask it for 2 September on the 3rd and it
 * answers for the 3rd — there is no parameter that would make it answer for a
 * day whose inputs have rolled past. An archive is therefore only possible if
 * each day is stored as it happens, and it starts empty rather than being
 * backfilled.
 */
export interface StoredDailyReport {
  day: string;
  discoveries: Discovery[];
  findings: number;
}

/** Reads one archived day, or null when that day was never written. */
export async function getDailyReport(day: string): Promise<StoredDailyReport | null> {
  const prisma = getPrisma();
  if (!prisma) return null;

  try {
    const row = await prisma.dailyReport.findUnique({ where: { day: new Date(`${day}T00:00:00Z`) } });
    if (!row) return null;
    return {
      day: toIsoDate(row.day),
      discoveries: row.payload as unknown as Discovery[],
      findings: row.findings,
    };
  } catch (error) {
    swallow('getDailyReport', error);
    return null;
  }
}

/**
 * Writes today's discoveries, once.
 *
 * Idempotent and lazy: the first render of the day stores what it produced and
 * every later render finds it already there. That is deliberately not a
 * scheduled job — a timer would need its own failure handling to guarantee the
 * page and the archive agree, whereas writing exactly what was rendered makes
 * disagreement impossible.
 */
export async function saveDailyReport(day: string, discoveries: Discovery[]): Promise<void> {
  const prisma = getPrisma();
  if (!prisma || discoveries.length === 0) return;

  try {
    await prisma.dailyReport.upsert({
      where: { day: new Date(`${day}T00:00:00Z`) },
      create: {
        day: new Date(`${day}T00:00:00Z`),
        payload: discoveries as unknown as object,
        findings: discoveries.length,
      },
      // The day's own numbers keep moving until it ends, so a later render
      // supersedes an earlier one rather than being discarded.
      update: { payload: discoveries as unknown as object, findings: discoveries.length },
    });
  } catch (error) {
    swallow('saveDailyReport', error);
  }
}

/**
 * Makes sure today's report exists before anything reads the archive.
 *
 * The write lived only in `/daily`'s own render, which reads correctly — store
 * exactly what was published — but quietly assumes `/daily` renders before
 * `/daily/archive` and the feed do. It does not. `next build` prerenders routes
 * in parallel workers with no ordering between them, so the first build of a
 * day produced an archive rendered against a table `/daily` had not written to
 * yet: today's findings visible on one page and "nothing archived yet" on the
 * next, which is exactly how this looked on 2026-09-08.
 *
 * So every route that reads the archive calls this first rather than trusting
 * the order. It costs a data-cache hit, not six aggregates — `getDailyDiscoveries`
 * is cached and the upsert is idempotent — and it keeps the guarantee that
 * matters, which is that the archived copy is the copy that was published.
 */
export async function ensureTodayReport(): Promise<void> {
  const discoveries = await getDailyDiscoveries().catch(() => []);
  await saveDailyReport(toIsoDate(new Date()), discoveries);
}

/**
 * The archive index, newest first.
 *
 * `minFindings` is what keeps thin days out of the crawlable set: a report with
 * one discovery is a page that exists rather than one worth indexing, and the
 * whole point of dated URLs is fresh entry points, not a thousand near-empty
 * ones.
 */
export async function listDailyReports(
  limit = 60,
  minFindings = 1,
): Promise<{ day: string; findings: number }[]> {
  const prisma = getPrisma();
  if (!prisma) return [];

  try {
    const rows = await prisma.dailyReport.findMany({
      where: { findings: { gte: minFindings } },
      orderBy: { day: 'desc' },
      take: limit,
      select: { day: true, findings: true },
    });
    return rows.map((row) => ({ day: toIsoDate(row.day), findings: row.findings }));
  } catch (error) {
    swallow('listDailyReports', error);
    return [];
  }
}

const cachedPatchSplit = cachedRead('patch-split', compute_getPatchSplit);

/** Keyed by brawler id. Entries through the cache, Map to callers. */
export async function getPatchSplit(patchDate: string): Promise<Map<number, PatchSplit>> {
  return new Map(await cachedPatchSplit(patchDate));
}

const cachedLadderMapForm = cachedRead('ladder-map-form', compute_getLadderMapForm);

/** Keyed by map name. Entries through the cache, Map to callers. */
export async function getLadderMapForm(): Promise<Map<string, MapForm[]>> {
  return new Map(await cachedLadderMapForm());
}
export const getDailyDiscoveries = cachedRead('daily-discoveries', compute_getDailyDiscoveries);
export const getBrawlerTrend = cachedRead('brawler-trend', compute_getBrawlerTrend);

/**
 * Every brawler's adjusted Ranked win rate per day, for the tier list's
 * trend lines (2026-11-10): one read of the stored daily snapshots
 * (competitive only, like getBrawlerTrend) instead of a hundred.
 */
async function compute_getRankedTrends(days = 14): Promise<Record<number, [string, number][]>> {
  const prisma = getPrisma();
  const out: Record<number, [string, number][]> = {};
  if (!prisma) return out;
  try {
    const since = new Date(Date.now() - days * 86_400_000);
    const rows = await prisma.brawlerStat.findMany({
      where: { snapshotDate: { gte: since } },
      orderBy: { snapshotDate: 'asc' },
      select: { brawlerId: true, snapshotDate: true, winRate: true, baselineWinRate: true, decidedSampleSize: true },
    });
    for (const row of rows) {
      const adjusted = normalizeWinRate(row.winRate, row.baselineWinRate, row.decidedSampleSize);
      if (adjusted === null) continue;
      (out[row.brawlerId] ??= []).push([toIsoDate(row.snapshotDate), adjusted]);
    }
    return out;
  } catch (error) {
    swallow('compute_getRankedTrends', error);
    return out;
  }
}

export const getRankedTrends = cachedRead('ranked-trends', compute_getRankedTrends);
const cachedBrawlerBuffies = cachedRead('brawler-buffies', compute_getBrawlerBuffies);

/** A brawler's buffies: from the precomputed table of all of them, else live. */
export async function getBrawlerBuffies(brawlerId: number, windowDays = 7): Promise<BrawlerBuffies | null> {
  if (windowDays === 7) {
    const all = await precomputed<Record<number, BrawlerBuffies>>('brawler-buffies:7');
    if (all) return all[brawlerId] ?? null;
  }
  return cachedBrawlerBuffies(brawlerId, windowDays);
}
const cachedBrawlerAbilityChoices = cachedRead('brawler-ability-choices', compute_getBrawlerAbilityChoices);

/** A brawler's ability choices: from the precomputed table of all of them, else live. */
export async function getBrawlerAbilityChoices(brawlerId: number, windowDays = 21): Promise<BrawlerAbilityChoices | null> {
  if (windowDays === 21) {
    const all = await precomputed<Record<number, BrawlerAbilityChoices>>('brawler-ability-choices:21');
    if (all) return all[brawlerId] ?? null;
  }
  return cachedBrawlerAbilityChoices(brawlerId, windowDays);
}
export const getLatestBrawlerStats = cachedRead('latest-brawler-stats', compute_getLatestBrawlerStats);
export const getBrawlerStat = cachedRead('brawler-stat', compute_getBrawlerStat);
export const getMetaMovers = cachedRead('meta-movers', compute_getMetaMovers);
export const getCoverageStats = cachedRead('coverage-stats', compute_getCoverageStats);
export const getTrophyGains = cachedRead('trophy-gains', compute_getTrophyGains);
export const getSkinUsage = cachedRead('skin-usage', compute_getSkinUsage);
export const getSkinCatalogue = cachedRead('skin-catalogue', compute_getSkinCatalogue);
export const getIconCatalogue = cachedRead('icon-catalogue', compute_getIconCatalogue);
export const getBrawlerSkins = cachedRead('brawler-skins', compute_getBrawlerSkins);
export const getIconUsage = cachedRead('icon-usage', compute_getIconUsage);
export const getReleasedBuffieCount = cachedRead('released-buffie-count', compute_getReleasedBuffieCount);
export const getRankedLeaderboard = cachedRead('ranked-leaderboard', compute_getRankedLeaderboard);
export const getCatalogChanges = cachedRead('catalog-changes', compute_getCatalogChanges);
const cachedIndexablePairs = cachedRead('indexable-pairs', () => computeIndexablePairs(null));

/**
 * The precompute job's sticky set when it is fresh; otherwise the plain top-30
 * set, which is the same thing minus the memory of the previous run.
 */
export async function getIndexablePairs(): Promise<[number, number][]> {
  return (await precomputed<[number, number][]>('indexable-pairs')) ?? cachedIndexablePairs();
}

/** Both brawlers in the ten most picked in Ranked this week. */
const CORE_PAIR_BRAWLERS = 10;

/**
 * The comparisons offered to search engines (2026-11-12): the linked set
 * (`getIndexablePairs`, which brawler pages link to and which stays
 * crawlable) narrowed to pairs of the ten most-picked brawlers, at most 45.
 * 117 were listed and Google had indexed almost none (AdSense "low value
 * content"); the rest stay live, linked and `follow`, just not indexed.
 */
export async function getCorePairs(): Promise<[number, number][]> {
  const [pairs, meta] = await Promise.all([getIndexablePairs(), getMetaIndex('ranked', 7)]);
  const top = new Set(
    [...meta.values()]
      .filter((s) => s.usageRate !== null)
      .sort((a, b) => (b.usageRate ?? 0) - (a.usageRate ?? 0))
      .slice(0, CORE_PAIR_BRAWLERS)
      .map((s) => s.brawlerId),
  );
  return pairs.filter(([a, b]) => top.has(a) && top.has(b));
}

/**
 * How the coin value of accounts is spread across the players we sample, as
 * 101 cut points (0th..100th percentile), for /account-value.
 *
 * Each player's latest roster snapshot in the last 14 days, priced with the
 * same table as `lib/progression` (power levels plus star powers, gadgets,
 * gears and hypercharges; buffies excluded there for the same reason). About
 * 27s over ~58,000 players, so only the precompute job runs it: a page that
 * finds no fresh row shows the value without the percentile.
 */
export interface AccountValueDistribution {
  population: number;
  /** cuts[p] = coin value at the p-th percentile, p = 0..100. */
  cuts: number[];
}

async function computeAccountValueDistribution(): Promise<AccountValueDistribution | null> {
  const prisma = getPrisma();
  if (!prisma) return null;
  try {
    const rows = await prisma.$queryRaw<{ players: bigint; cuts: number[] }[]>`
      WITH d AS (
        SELECT player_tag, max(snapshot_date) AS md FROM player_brawler_snapshots
        WHERE snapshot_date >= current_date - 14 GROUP BY 1),
      v AS (
        SELECT s.player_tag,
          sum((ARRAY[0,20,55,130,270,560,1040,1840,3090,4965,7765])[least(greatest(s.power,1),11)]
            + 2000 * cardinality(s.star_power_ids) + 1000 * cardinality(s.gadget_ids)
            + 1000 * cardinality(s.gear_ids) + 5000 * cardinality(s.hyper_charge_ids))::float8 AS coins
        FROM player_brawler_snapshots s
        JOIN d ON d.player_tag = s.player_tag AND d.md = s.snapshot_date
        GROUP BY 1)
      SELECT count(*) AS players,
        percentile_disc(ARRAY(SELECT g / 100.0 FROM generate_series(0, 100) g)) WITHIN GROUP (ORDER BY coins) AS cuts
      FROM v
    `;
    const row = rows[0];
    if (!row || Number(row.players) < 1000 || !Array.isArray(row.cuts)) return null;
    return { population: Number(row.players), cuts: row.cuts.map(Number) };
  } catch (error) {
    swallow('computeAccountValueDistribution', error);
    return null;
  }
}

/** The stored distribution, or null when the job has not produced a fresh one. */
export async function getAccountValueDistribution(): Promise<AccountValueDistribution | null> {
  return precomputed<AccountValueDistribution>('account-value-dist');
}

/** For the precompute job: the sticky set, seeded from the last stored one. */
async function computeStickyIndexablePairs(): Promise<[number, number][]> {
  const prisma = getPrisma();
  // The previous set regardless of age: an old memory still beats none.
  const row = prisma
    ? await prisma.precomputedRead.findUnique({ where: { key: 'indexable-pairs' } }).catch(() => null)
    : null;
  const previous = Array.isArray(row?.value) ? (row.value as [number, number][]) : null;
  return computeIndexablePairs(previous);
}
