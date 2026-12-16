import 'server-only';

import { coachGame, type CoachGame, type CoachRead, type CoachReads, redraftGame, type RedraftRead } from '@/lib/coach';
import { bracketForTier } from '@/lib/rank-brackets';
import {
  getBracketMapPicks,
  getBracketRoster,
  getLadderMapForm,
  getMetaIndex,
  getPairingReader,
  getRankedMapPicks,
  type MapForm,
  RANKED_MAP_WINDOW_DAYS,
  type ScoredBrawler,
} from '@/lib/stats';

type RankedMapPicks = Awaited<ReturnType<typeof getRankedMapPicks>>[number];

/**
 * The coach's numbers (lib/coach): what a draft is read against, as in
 * lib/bubble-review's `draftInputs`, loaded once per rank for every game
 * asked about. Ranked results on the map at the game's rank, then at every
 * rank, then trophy results there; matchups at that rank where it has enough.
 */
async function rankReads(bracket: number | undefined) {
  const [maps, against, beside, meta, roster] = await Promise.all([
    bracket ? getBracketMapPicks(bracket, 60).catch(() => []) : Promise.resolve([] as RankedMapPicks[]),
    getPairingReader('enemy', 21, bracket),
    getPairingReader('ally', 21, bracket),
    getMetaIndex('ranked', 7).catch(() => new Map<number, ScoredBrawler>()),
    bracket ? getBracketRoster(bracket).catch(() => null) : Promise.resolve(null),
  ]);
  const overall = new Map<number, number>();
  for (const e of [...meta.values(), ...(roster?.scored ?? [])]) {
    if (e.normalizedWinRate !== null) overall.set(e.brawlerId, e.normalizedWinRate);
  }
  return { maps, against, beside, overall };
}

/** From Mythic a Ranked brawler has to be power 11; anywhere else one nearly there will do. */
const MYTHIC = 13;

/** The brawlers a player could have picked in a game, by how far they are upgraded. */
export function readyFor(brawlers: readonly { id: number; power: number }[]): (game: CoachGame) => Set<number> {
  const at = (power: number) => new Set(brawlers.filter((b) => b.power >= power).map((b) => b.id));
  const ready = { mythic: at(11), rest: at(9) };
  return (game) => (game.tier >= MYTHIC ? ready.mythic : ready.rest);
}

export async function coachGames(
  games: CoachGame[],
  /** The brawlers the player could have picked in this game, or null for any. */
  owned: (game: CoachGame) => Set<number> | null,
): Promise<(CoachRead | null)[]> {
  const reads = await gameReads(games);
  return games.map((game, i) => {
    const r = reads[i];
    return r && coachGame(game, r, owned(game));
  });
}

/** One lost draft to play with, the coach's numbers for every swap. */
export async function redraft(game: CoachGame, owned: Set<number> | null): Promise<RedraftRead | null> {
  const [reads] = await gameReads([game]);
  return reads && redraftGame(game, reads, owned);
}

async function gameReads(games: CoachGame[]): Promise<(CoachReads | null)[]> {
  const bracketOf = (g: CoachGame) => bracketForTier(g.tier)?.id;
  const brackets = [...new Set(games.map(bracketOf))];
  const maps = [...new Set(games.map((g) => g.map))];
  const [reads, everyRank, ladder] = await Promise.all([
    Promise.all(brackets.map(async (b) => [b, await rankReads(b)] as const)).then((r) => new Map(r)),
    Promise.all(
      maps.map(async (m) => [m, await getRankedMapPicks(60, RANKED_MAP_WINDOW_DAYS, { mapName: m }).catch(() => [])] as const),
    ).then((r) => new Map(r)),
    getLadderMapForm().catch(() => new Map<string, MapForm[]>()),
  ]);

  return games.map((game) => {
    const rank = reads.get(bracketOf(game));
    if (!rank) return null;
    const enough = (m: RankedMapPicks) => m.mapName === game.map && m.picks.length >= 6;
    const ranked = rank.maps.find(enough) ?? (everyRank.get(game.map) ?? []).find(enough);
    // A trophy game is read against trophy games first: another crowd plays them.
    const trophy = ladder.get(game.map) ?? [];
    const rows: MapForm[] =
      ranked && (game.tier > 0 || trophy.length < 6)
        ? ranked.picks.map((p) => ({ brawlerId: p.brawlerId, battles: p.decidedSampleSize, winRate: p.winRate, adjusted: p.score }))
        : trophy;
    return { mapForm: new Map(rows.map((r) => [r.brawlerId, r])), overall: rank.overall, against: rank.against, beside: rank.beside };
  });
}
