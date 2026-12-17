import { latestBatch, measuredDelta, type BalanceMark } from '@/lib/balance-marks';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getBrawlerWiki, type BalanceChange } from '@/lib/brawler-wiki';
import { cached } from '@/lib/cached';
import { okResponse } from '@/lib/route-helpers';
import { getPatchSplit } from '@/lib/stats';
import type { BABrawler } from '@/types/brawlapi';

export const dynamic = 'force-dynamic';

/** Wiki pages read at once: a cold read is the whole roster, about a hundred pages. */
const AT_ONCE = 6;

async function compute(day: string): Promise<{ date: string | null; marks: Record<number, BalanceMark> }> {
  const art = await getBrawlerArtMap().catch(() => new Map<number, BABrawler>());
  const roster = [...art.values()].map((b) => ({ id: b.id, name: b.name }));
  const histories: { brawlerId: number; history: BalanceChange[] }[] = [];
  for (let i = 0; i < roster.length; i += AT_ONCE) {
    const pages = await Promise.all(roster.slice(i, i + AT_ONCE).map((b) => getBrawlerWiki(b.name).catch(() => null)));
    pages.forEach((w, j) => {
      if (w?.history.length) histories.push({ brawlerId: roster[i + j].id, history: w.history });
    });
  }
  const { date, marks } = latestBatch(histories, new Date(`${day}T12:00:00Z`));
  if (!date) return { date: null, marks: {} };
  const split = await getPatchSplit(date).catch(() => new Map());
  const out: Record<number, BalanceMark> = {};
  for (const [id, m] of marks) out[id] = { ...m, delta: measuredDelta(split.get(id)) };
  return { date, marks: out };
}

/*
 * One computation per process at a time: unstable_cache does not share a
 * miss, and a cold read here is a hundred wiki pages (the 2026-11-11 lesson
 * in lib/stats cachedRead).
 */
let running: { day: string; work: Promise<Awaited<ReturnType<typeof compute>>> } | null = null;
const shared = (day: string) => {
  if (running?.day === day) return running.work;
  const work = compute(day);
  running = { day, work };
  void work.finally(() => {
    if (running?.work === work) running = null;
  }).catch(() => {});
  return work;
};
const getBalanceMarks = cached('balance-marks-2', shared, 21_600);

/**
 * GET /api/bubble/balance -- the panel's buff and nerf marks (2026-12-17).
 *
 *   { date: "2026-11-03" | null, marks: { [brawlerId]: { kind, date, delta } } }
 *
 * `kind`: buff, nerf, mixed (both) or change (a rework, neither). `delta`:
 * adjusted Ranked win rate after minus before, a fraction, null until three
 * days of snapshots after the change. Empty once the newest batch is two
 * months old. The same for everyone, so cached at the edge.
 */
export async function GET() {
  const day = new Date().toISOString().slice(0, 10);
  const body = await getBalanceMarks(day).catch(() => ({ date: null, marks: {} }));
  return okResponse(body, 3600);
}
