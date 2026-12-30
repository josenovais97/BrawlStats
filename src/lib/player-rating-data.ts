import 'server-only';

import { getBattleLog } from '@/lib/bs-api';
import { NO_COMBAT, addTotals, type CombatTotals } from '@/lib/combat';
import { gamesSeenInKept } from '@/lib/kept-games';
import { MIN_RATING_GAMES, MIN_SCALE_GAMES, RATING_DAYS, poolSize, ratingScale, sinceDayIn, type RatingScale, type RatingSums } from '@/lib/player-rating';
import { getPrisma } from '@/lib/prisma';
import { gamesFromLog, mergeGames, rowsForMissingDays, seasonView, type SeasonView } from '@/lib/ranked-season';
import { getPlayerRankedSeason, precomputed, windowStartUtc } from '@/lib/stats';

/** What an average player does with a brawler in a game (`damage` a second). */
interface Average {
  kills: number;
  deaths: number;
  stars: number;
  damage: number;
}

/** The scale and the averages the cards are read against, as stored. */
export interface StoredScale {
  scale: RatingScale;
  average: Record<string, Average>;
}

export const RATING_SCALE_KEY = 'player-rating-scale';
/** A brawler with fewer games than this in the window has no average. */
const MIN_BRAWLER_GAMES = 300;

interface SumRow extends Omit<RatingSums, 'pool'> {
  pool: number[];
  /** The last elo read off their profile; null for a player whose profile was never read. */
  elo: number | null;
}

/**
 * Every Ranked player's sums over the window, and the scale they make. About
 * ten seconds, so only scripts/precompute.ts runs it; a page or a route reads
 * the stored row (`getRatingScale`) and does without when there is none.
 */
export async function computeRatingScale(): Promise<StoredScale | null> {
  const prisma = getPrisma();
  if (!prisma) return null;
  const since = windowStartUtc(RATING_DAYS);
  const averages = await prisma.$queryRaw<({ id: number } & Average)[]>`
    SELECT brawler_id AS id, SUM(kills)::float8 / SUM(games) AS kills, SUM(deaths)::float8 / SUM(games) AS deaths,
           SUM(stars)::float8 / SUM(games) AS stars, SUM(damage)::float8 / GREATEST(1, SUM(seconds)) AS damage
    FROM player_ranked_combat_daily WHERE day >= ${since}
    GROUP BY 1 HAVING SUM(games) >= ${MIN_BRAWLER_GAMES}`;
  if (averages.length === 0) return null;
  const rows = await prisma.$queryRaw<SumRow[]>`
    WITH avg AS (
      SELECT brawler_id, SUM(kills)::float8 / SUM(games) AS k, SUM(deaths)::float8 / SUM(games) AS d,
             SUM(stars)::float8 / SUM(games) AS s, SUM(damage)::float8 / GREATEST(1, SUM(seconds)) AS dps
      FROM player_ranked_combat_daily WHERE day >= ${since}
      GROUP BY 1 HAVING SUM(games) >= ${MIN_BRAWLER_GAMES}
    ), each AS (
      SELECT c.player_tag, c.brawler_id, SUM(c.games) AS games, SUM(c.kills) AS kills, SUM(c.deaths) AS deaths,
             SUM(c.stars) AS stars, SUM(c.damage)::float8 AS damage, SUM(c.seconds) AS seconds
      FROM player_ranked_combat_daily c WHERE c.day >= ${since} GROUP BY 1, 2
    ), fought AS (
      SELECT e.player_tag, SUM(e.games)::int AS games,
             SUM(e.kills)::int AS kills, SUM(e.games * a.k)::float8 AS "xKills",
             SUM(e.deaths)::int AS deaths, SUM(e.games * a.d)::float8 AS "xDeaths",
             SUM(e.damage)::float8 AS damage, SUM(e.seconds * a.dps)::float8 AS "xDamage",
             SUM(e.stars)::int AS stars, SUM(e.games * a.s)::float8 AS "xStars",
             ARRAY_AGG(e.games::int) AS pool
      FROM each e JOIN avg a USING (brawler_id) GROUP BY 1 HAVING SUM(e.games) >= ${MIN_SCALE_GAMES}
    ), decided AS (
      SELECT player_tag, SUM(competitive_decided)::int AS decided, SUM(competitive_wins)::int AS won
      FROM player_battle_daily WHERE day >= ${since} GROUP BY 1
    )
    SELECT f.games, f.kills, f."xKills", f.deaths, f."xDeaths", f.damage, f."xDamage", f.stars, f."xStars", f.pool,
           d.decided, d.won, p.ranked_elo AS elo
    FROM fought f JOIN decided d USING (player_tag) LEFT JOIN sampled_players p ON p.tag = f.player_tag
    WHERE d.decided >= ${MIN_SCALE_GAMES}`;
  if (rows.length < 500) return null;
  return {
    scale: ratingScale(rows.map((r) => ({ ...r, pool: poolSize(r.pool) }))),
    average: Object.fromEntries(averages.map(({ id, ...a }) => [String(id), a])),
  };
}

/** The stored scale, or null until the job has run once. Never computed on a request. */
export const getRatingScale = () => precomputed<StoredScale>(RATING_SCALE_KEY);

/** A player's sums from games with numbers, brawler by brawler. */
export function sumsOf(byBrawler: Map<number, CombatTotals>, average: StoredScale['average'], decided: number, won: number): RatingSums {
  const s: RatingSums = { games: 0, kills: 0, xKills: 0, deaths: 0, xDeaths: 0, damage: 0, xDamage: 0, stars: 0, xStars: 0, decided, won, pool: 0 };
  const played: number[] = [];
  for (const [id, t] of byBrawler) {
    const a = average[String(id)];
    if (!a) continue;
    played.push(t.games);
    s.games += t.games;
    s.kills += t.kills;
    s.xKills += t.games * a.kills;
    s.deaths += t.deaths;
    s.xDeaths += t.games * a.deaths;
    s.damage += t.damage;
    s.xDamage += t.seconds * a.damage;
    s.stars += t.stars;
    s.xStars += t.games * a.stars;
  }
  s.pool = poolSize(played);
  return s;
}

export interface PlayerSums {
  sums: RatingSums;
  /** The most played brawler in those games. */
  main: number | null;
  /** The first day with a game in them: a comparison asks the other card for the same days (2.7.1). */
  from: string | null;
}

/**
 * One player's games in the window: what the sampler kept plus the live log,
 * with the Supporters' kept games for days nothing else covers (all of them
 * for a player the sampler does not follow). `since` (YYYY-MM-DD) narrows the
 * window, for a comparison on the same days. Ranked only (owner, 2026-12-29):
 * with too few Ranked games there is no card.
 */
export async function playerSums(tag: string, average: StoredScale['average'], since?: string | null): Promise<PlayerSums | null> {
  const day = (ms: number) => new Date(ms).toISOString().slice(0, 10);
  const now = Date.now();
  const from = sinceDayIn(since, day(now - (RATING_DAYS - 1) * 86_400_000), day(now));
  const start = Date.parse(`${from}T00:00:00Z`);
  // The log is the last 25 battles. For a player the site does not follow that
  // was the whole card, so a friend's one good evening stood against four weeks
  // of the Supporter they always play with (owner, 2026-12-30). The games kept
  // for Supporters they played with or against fill in the rest of the window.
  const [data, log, seen] = await Promise.all([
    getPlayerRankedSeason(tag, from, day(now + 86_400_000)),
    getBattleLog(tag).then((r) => r.items).catch(() => []),
    gamesSeenInKept(tag, start).catch(() => []),
  ]);
  const live = gamesFromLog(log, tag).filter((g) => g.time >= start);
  const rows = data?.rows ?? [];
  const stored = data?.games ?? [];
  let view: SeasonView;
  let byBrawler: Map<number, CombatTotals>;
  if (rows.length === 0) {
    view = seasonView([], stored, seen.length ? mergeGames(seen, live) : live, now, data?.combat ?? []);
    byBrawler = view.combat.byBrawler;
  } else {
    // Followed, perhaps only since yesterday: the days before come from the kept games.
    const fill = rowsForMissingDays(seen, { rows, stored, log: live });
    view = seasonView([...rows, ...fill.rows], stored, live, now, data?.combat ?? []);
    // Those days have no single game and no stored day sums, so their numbers are added whole.
    byBrawler = new Map(view.combat.byBrawler);
    for (const d of fill.combat) byBrawler.set(d.brawlerId, addTotals(byBrawler.get(d.brawlerId) ?? NO_COMBAT, d));
  }
  const most = (m: Map<number, CombatTotals>) => [...m].sort((a, b) => b[1].games - a[1].games)[0]?.[0] ?? null;
  const ranked = sumsOf(byBrawler, average, view.games, view.wins);
  const first = view.days.find((d) => d.games > 0)?.day ?? null;
  return ranked.games >= MIN_RATING_GAMES ? { sums: ranked, main: most(byBrawler), from: first } : null;
}
