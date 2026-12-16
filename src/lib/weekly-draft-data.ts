import 'server-only';

import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { isOptedOut } from '@/lib/opted-out';
import { OUTDRAFT_RANKS, outdraftEdges, outdraftMap } from '@/lib/outdraft';
import { getPrisma } from '@/lib/prisma';
import { getBracketMapPicks, getBracketRoster, getPairingReader } from '@/lib/stats';
import { addDays, playDraft, WEEKLY_MAPS, weeklyMaps, type WeeklyBoard } from '@/lib/weekly-draft';
import type { BABrawler } from '@/types/brawlapi';

/*
 * A week's board is made once, by the first phone that asks in that week, and
 * kept: rates move every day, and a draft has to be worth the same points on
 * Sunday as it was on Monday. Held in memory too, it never changes.
 */
const boards = new Map<string, WeeklyBoard>();
const asDate = (day: string) => new Date(`${day}T00:00:00Z`);

export async function weeklyBoard(week: string): Promise<WeeklyBoard | null> {
  const held = boards.get(week);
  if (held) return held;
  const prisma = getPrisma();
  if (!prisma) return null;
  const stored = async (w: string) => (await prisma.bubbleWeeklyBoard.findUnique({ where: { week: asDate(w) } }))?.data as WeeklyBoard | undefined;
  let board = await stored(week);
  if (!board) {
    const last = await stored(addDays(week, -7));
    const made = await makeBoard(week, last?.maps.map((m) => m.k) ?? []);
    if (!made) return null;
    // Two phones can be first at once: the one that is kept is everyone's.
    await prisma.bubbleWeeklyBoard.createMany({ data: [{ week: asDate(week), data: made as object }], skipDuplicates: true });
    board = (await stored(week)) ?? made;
  }
  boards.set(week, board);
  for (const old of [...boards.keys()].sort().slice(0, -3)) boards.delete(old);
  return board;
}

/** Five maps at Mythic, the first rank that drafts, with the numbers the free Outdraft has (api/bubble/outdraft). */
async function makeBoard(week: string, last: string[]): Promise<WeeklyBoard | null> {
  const rank = OUTDRAFT_RANKS[0];
  const [art, picks, roster, reader] = await Promise.all([
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getBracketMapPicks(rank.id, 60).catch(() => []),
    getBracketRoster(rank.id).catch(() => null),
    getPairingReader('enemy', 21, rank.id).catch(() => null),
  ]);
  if (!roster || !reader || art.size === 0) return null;
  const overall = roster.scored
    .filter((b) => b.normalizedWinRate !== null && art.has(b.brawlerId))
    .sort((a, b) => b.decidedSampleSize - a.decidedSampleSize)
    .map((b) => ({ brawlerId: b.brawlerId, rate: b.normalizedWinRate! }));
  const all = picks
    .map((m) => outdraftMap({ ...m, picks: m.picks.filter((p) => art.has(p.brawlerId)) }, overall))
    .filter((m) => m !== null);
  const maps = weeklyMaps(week, all, last);
  if (maps.length < WEEKLY_MAPS) return null;
  const ids = [...new Set(maps.flatMap((m) => m.pool))].sort((a, b) => a - b);
  return { rank: rank.slug, maps, ids, vs: outdraftEdges(ids, (id) => reader([id])) };
}

/** Counts a finished draft. The first one on a map stays; the points that count come back. */
export async function recordDraft(tag: string, week: string, map: number, bans: number[], picks: number[]): Promise<number | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const board = await weeklyBoard(week);
  const played = board && playDraft(week, board, map, bans, picks);
  if (!played) return null;
  const row = await prisma.bubbleWeekly.upsert({
    where: { tag_week_map: { tag, week: asDate(week), map } },
    create: { tag, week: asDate(week), map, points: played.points, picks },
    update: {},
    select: { points: true },
  });
  return row.points;
}

export interface WeeklyResults {
  /** By tag: a map's points and the three brawlers, null where it has not been drafted. */
  results: Record<string, ({ p: number; b: number[] | null } | null)[]>;
  /** Where `tag` stands among everyone who drafted all five, or null before it has. */
  place: { n: number; of: number } | null;
}

/**
 * The week so far for a player and their friends. What a friend picked is
 * told only for maps the player has drafted too: before that it would give
 * the answer away.
 */
export async function weeklyResults(tag: string | null, friends: readonly string[], week: string): Promise<WeeklyResults> {
  const prisma = getPrisma();
  const wanted = [...new Set([...(tag ? [tag] : []), ...friends])].filter((t) => !isOptedOut(t));
  if (!prisma || wanted.length === 0) return { results: {}, place: null };
  const rows = await prisma.bubbleWeekly.findMany({
    where: { tag: { in: wanted }, week: asDate(week) },
    select: { tag: true, map: true, points: true, picks: true },
  });
  const done = new Set(rows.filter((r) => r.tag === tag).map((r) => r.map));
  const results: WeeklyResults['results'] = {};
  for (const r of rows) {
    if (r.map < 0 || r.map >= WEEKLY_MAPS) continue;
    (results[r.tag] ??= Array<null>(WEEKLY_MAPS).fill(null))[r.map] = { p: r.points, b: done.has(r.map) ? r.picks : null };
  }
  if (!tag || done.size < WEEKLY_MAPS) return { results, place: null };
  const own = rows.filter((r) => r.tag === tag).reduce((sum, r) => sum + r.points, 0);
  const [at] = await prisma.$queryRaw<{ ahead: bigint; all: bigint }[]>`
    SELECT COUNT(*) FILTER (WHERE total > ${own}) AS ahead, COUNT(*) AS all
    FROM (SELECT SUM(points) AS total FROM bubble_weekly WHERE week = ${week}::date GROUP BY tag HAVING COUNT(*) = ${WEEKLY_MAPS}) t
  `;
  return { results, place: { n: Number(at?.ahead ?? 0) + 1, of: Number(at?.all ?? 1) } };
}
