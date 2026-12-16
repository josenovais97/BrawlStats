import { RANK_BRACKETS, type RankBracket } from '@/lib/rank-brackets';

/**
 * "Outdraft the Bubble" (Bubble 2.1, 2026-12-16): a Ranked draft played
 * against the app on the phone. One answer holds everything a draft is scored
 * by at one rank, so the game itself asks the site for nothing: every map's
 * brawlers with their rate there, and how each brawler does against each
 * other one. The phone adds them up the way `draftChance` does
 * (lib/draft-autopsy): a side's mean rate plus its mean edge against the
 * other line-up.
 *
 * Client-safe and pure: the route brings the reads.
 */

/** The ranks there is an opponent for: Mythic, Legendary and Masters, where Ranked has bans and drafts. */
export const OUTDRAFT_RANKS: RankBracket[] = RANK_BRACKETS.filter((b) => b.id >= 2);

/** Brawlers to choose from on a map: six bans and six picks leave half of them on the board. */
export const POOL = 24;

/** A matchup with this many games counts half; thin ones hardly move the score. */
const EDGE_SHRINK = 150;

export interface OutdraftMapInput {
  mode: string;
  mapName: string;
  /** Brawlers with their own rate on this map, best sampled first. */
  picks: { brawlerId: number; score: number; decidedSampleSize: number }[];
}

export interface OutdraftMap {
  m: string;
  k: string;
  /** Brawler ids, and each one's rate here in tenths of a percent. */
  pool: number[];
  rate: number[];
}

/** One map's board: its own brawlers, most played first, filled up with the rank's most played ones. */
export function outdraftMap(
  map: OutdraftMapInput,
  /** Every brawler's rate at the rank, most played first. */
  overall: readonly { brawlerId: number; rate: number }[],
  size = POOL,
): OutdraftMap | null {
  const own = [...map.picks].sort((a, b) => b.decidedSampleSize - a.decidedSampleSize).slice(0, size);
  const seen = new Set(own.map((p) => p.brawlerId));
  const rest = overall.filter((b) => !seen.has(b.brawlerId)).slice(0, size - own.length);
  const all = [...own.map((p) => ({ id: p.brawlerId, rate: p.score })), ...rest.map((b) => ({ id: b.brawlerId, rate: b.rate }))];
  if (all.length < size) return null;
  return { m: map.mode, k: map.mapName, pool: all.map((b) => b.id), rate: all.map((b) => Math.round(b.rate * 1000)) };
}

/**
 * `ids` against `ids`, row by row: what meeting the column's brawler does to
 * the row's win rate, in tenths of a percent, shrunk by how many games say so.
 */
export function outdraftEdges(
  ids: readonly number[],
  against: (otherId: number) => ReadonlyMap<number, { edge: number; decidedSampleSize: number }>,
): number[][] {
  const columns = ids.map((id) => against(id));
  return ids.map((id) =>
    ids.map((other, i) => {
      if (other === id) return 0;
      const score = columns[i].get(id);
      if (!score) return 0;
      return Math.round((1000 * score.edge * score.decidedSampleSize) / (score.decidedSampleSize + EDGE_SHRINK)) || 0;
    }),
  );
}
