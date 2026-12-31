import type { NextRequest } from 'next/server';

import { errorResponse, okResponse } from '@/lib/route-helpers';
import { bracketBySlug } from '@/lib/rank-brackets';
import {
  type CounterScore,
  RANKED_MAP_WINDOW_DAYS,
  getAllyScores,
  getBracketMapEveryone,
  getBracketMapPicks,
  getCounterScores,
  getRankedMapPicks,
  getSafePicks,
} from '@/lib/stats';
import type { RankedMapPick } from '@/types/stats';

/**
 * GET /api/v1/draft-suggest?map=Belle%27s%20Rock&enemies=1,2&allies=3&bans=4,5&rank=legendary
 *
 * `rank` (a bracket slug, optional) answers for that rank's lobbies: the
 * map's picks at that rank and the matchups measured there. Anything too
 * thin at the rank falls back to every rank rather than disappearing.
 *
 * `n` (optional, 14 without it, at most 60) is how many picks come back: the
 * Bubble asks for more since 2.5, to leave out the ones the player does not
 * have and still show a full list.
 *
 * `mine` (optional, one brawler id, Bubble 2.6) is the brawler the player is
 * about to lock. When it is not among the picks (below average on the map, or
 * seldom played at the rank) it comes back as `mine`, scored like a pick from
 * the rank's whole list of the map, so the bar can still show its number and
 * warn about it. Only for a map with a list at the rank.
 *
 * `rest=1` (optional, Bubble 2.7.1) adds `rest`: every other brawler with as
 * many games on the map at the rank as the least played pick, scored the same
 * way, best first. The picks
 * keep only the ones over 50% there, about 23 of the roster, and a player with
 * sixteen brawlers at Power 11 was left with three or four of them.
 *
 * What to pick, given a map and who has already been taken.
 *
 * The same three numbers the site's draft helper adds up — the brawler's
 * measured form on this map, its edge against the enemies named, and its edge
 * alongside the team-mates named — so the overlay and the website cannot give
 * different answers to the same draft.
 *
 * Fetched per selection rather than precomputed. A draft is combinatorial: one
 * map times the bans times two partial line-ups is not a set anything can ship
 * to a phone in advance. `getCounterScores` and `getAllyScores` each answer for
 * the *whole roster* in one grouped query, so the cost is two round trips no
 * matter how many candidates come back.
 *
 * Under `/api/`, which `robots.txt` already disallows — see `lib/crawl-policy`.
 */

/** Enough for a draft; the tail is brawlers nobody is choosing. */
const RETURN = 14;
const MOST = 60;

/** Guards the query: a draft has three enemies and two team-mates, plus bans. */
const MAX_IDS = 12;

/**
 * The Bubble's reason under a pick (2.6): the one enemy it beats hardest and
 * the one team-mate it fits best. Each edge is shrunk toward zero by its
 * sample, as the safe picks' are, so one thinly measured matchup does not name
 * itself. Null when nothing named is on its side.
 */
const REASON_SHRINK = 60;

type Named = readonly (readonly [number, Map<number, CounterScore>])[];

/**
 * The named brawler with the biggest shrunk edge for this one: above zero
 * ([sign] 1, what it beats or fits) or below it ([sign] -1, what beats it).
 */
function strongest(named: Named, brawlerId: number, sign: 1 | -1 = 1): { brawlerId: number; edge: number } | null {
  let top: { brawlerId: number; edge: number } | null = null;
  for (const [other, scores] of named) {
    const score = scores.get(brawlerId);
    if (!score || score.decidedSampleSize <= 0) continue;
    const edge = (score.edge * score.decidedSampleSize) / (score.decidedSampleSize + REASON_SHRINK);
    if (edge * sign > 0 && (!top || edge * sign > top.edge * sign)) top = { brawlerId: other, edge: Math.round(edge * 10000) / 10000 };
  }
  return top;
}

function ids(raw: string | null): number[] {
  if (!raw) return [];
  return raw
    .split(',')
    .map((part) => Number(part.trim()))
    .filter((n) => Number.isInteger(n) && n > 0)
    .slice(0, MAX_IDS);
}

export async function GET(request: NextRequest) {
  try {
    const params = request.nextUrl.searchParams;
    const mapName = params.get('map')?.trim();
    if (!mapName) return okResponse({ mapName: null, picks: [] });

    const enemies = ids(params.get('enemies'));
    const allies = ids(params.get('allies'));
    const taken = new Set([...ids(params.get('bans')), ...enemies, ...allies]);
    const bracket = bracketBySlug(params.get('rank'))?.id;
    const asked = Number(params.get('n'));
    const count = Number.isInteger(asked) && asked > 0 ? Math.min(asked, MOST) : RETURN;
    const mine = ids(params.get('mine'))[0];
    const wantsRest = params.get('rest') === '1';

    /*
     * The map first, because it is the floor everything else adjusts. `only`
     * narrows the roll-up to this one map rather than reading the whole pool
     * and filtering in memory.
     */
    const [maps, rankMaps, counters, synergies] = await Promise.all([
      getRankedMapPicks(60, RANKED_MAP_WINDOW_DAYS, { mapName }).catch(() => []),
      bracket ? getBracketMapPicks(bracket, 60).catch(() => []) : Promise.resolve([]),
      enemies.length > 0
        ? getCounterScores(enemies, 21, bracket).catch(() => new Map())
        : Promise.resolve(new Map()),
      allies.length > 0
        ? getAllyScores(allies, 21, bracket).catch(() => new Map())
        : Promise.resolve(new Map()),
    ]);

    // The map at this rank when it has a list there, else every rank's.
    const rankMap = rankMaps.find((m) => m.mapName === mapName && m.picks.length > 0);
    const map = rankMap ?? maps.find((m) => m.mapName === mapName) ?? maps[0];
    if (!map) return okResponse({ mapName, picks: [] });

    /*
     * One named brawler at a time, for the reasons. The matrices are cached by
     * the calls above, so these are sums in memory, not queries.
     */
    const empty = new Map<number, CounterScore>();
    const [perEnemy, perAlly] = await Promise.all([
      Promise.all(enemies.map(async (id) => [id, await getCounterScores([id], 21, bracket).catch(() => empty)] as const)),
      Promise.all(allies.map(async (id) => [id, await getAllyScores([id], 21, bracket).catch(() => empty)] as const)),
    ]);

    const score = (pick: RankedMapPick) => {
      const counter = counters.get(pick.brawlerId);
      const synergy = synergies.get(pick.brawlerId);
      return {
        brawlerId: pick.brawlerId,
        brawlerName: pick.brawlerName,
        mapScore: pick.score,
        battles: pick.decidedSampleSize,
        counterEdge: counter?.edge ?? null,
        allyEdge: synergy?.edge ?? null,
        beats: strongest(perEnemy, pick.brawlerId),
        fits: strongest(perAlly, pick.brawlerId),
        losesTo: strongest(perEnemy, pick.brawlerId, -1),
        /*
         * Simply added, and that is deliberate.
         *
         * Half a point of counter edge is worth about as much as half a point
         * of map score. Nothing subtler is defensible on samples this size,
         * and all three are measured the same way — against the brawler's own
         * overall rate — so they are already on one scale.
         */
        total: pick.score + (counter?.edge ?? 0) + (synergy?.edge ?? 0),
      };
    };
    const picks = map.picks
      .filter((pick) => !taken.has(pick.brawlerId))
      .map(score)
      .sort((a, b) => b.total - a.total)
      .slice(0, count);

    // The rank's whole list of the map, for the player's own brawler when it is not a pick and for `rest` (see above).
    const others = new Set(picks.map((p) => p.brawlerId));
    const everyone =
      bracket !== undefined && map === rankMap && (wantsRest || (mine && !taken.has(mine) && !others.has(mine)))
        ? (await getBracketMapEveryone(bracket, map.mapName).catch(() => [])).filter((p) => !taken.has(p.brawlerId) && !others.has(p.brawlerId))
        : [];
    const own = mine ? everyone.find((p) => p.brawlerId === mine) : undefined;
    // Held to the picks' own floor on games: Trunk stood at 61%, over every pick, on 48 of them.
    const least = Math.min(...map.picks.map((p) => p.decidedSampleSize));
    const rest = wantsRest
      ? everyone.filter((p) => p.decidedSampleSize >= least).map(score).sort((a, b) => b.total - a.total)
      : undefined;

    /*
     * Safe first picks, only while the enemy has picked nothing: once they
     * have, the counter edges above answer the real question. Bans and
     * team-mates are out of the running on both sides: nobody can pick them.
     */
    const safe =
      enemies.length === 0
        ? await getSafePicks(map.picks.filter((p) => !taken.has(p.brawlerId)), bracket).catch(() => [])
        : [];

    return okResponse({ mapName: map.mapName, mode: map.mode, picks, safe, ...(own ? { mine: score(own) } : {}), ...(rest ? { rest } : {}) }, 300);
  } catch (error) {
    return errorResponse(error);
  }
}
