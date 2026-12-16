import type { NextRequest } from 'next/server';

import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { OUTDRAFT_RANKS, outdraftEdges, outdraftMap } from '@/lib/outdraft';
import { outdraftView } from '@/lib/outdraft-view';
import { okResponse } from '@/lib/route-helpers';
import { getBracketMapPicks, getBracketRoster, getPairingReader } from '@/lib/stats';
import type { BABrawler } from '@/types/brawlapi';

/**
 * GET /api/bubble/outdraft?rank=mythic|legendary|masters&lang= — everything
 * "Outdraft the Bubble" needs at one rank (Bubble 2.1, lib/outdraft). The same
 * bytes for every player, so the edge answers nearly all of them, and the
 * phone keeps its copy for a day.
 */
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const rank = OUTDRAFT_RANKS.find((r) => r.slug === q.get('rank')) ?? OUTDRAFT_RANKS[0];
  const [art, picks, roster, reader] = await Promise.all([
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getBracketMapPicks(rank.id, 60).catch(() => []),
    getBracketRoster(rank.id).catch(() => null),
    getPairingReader('enemy', 21, rank.id).catch(() => null),
  ]);
  if (!roster || !reader || picks.length === 0) return Response.json({ error: 'no data' }, { status: 503 });

  const overall = roster.scored
    .filter((b) => b.normalizedWinRate !== null && art.has(b.brawlerId))
    .sort((a, b) => b.decidedSampleSize - a.decidedSampleSize)
    .map((b) => ({ brawlerId: b.brawlerId, rate: b.normalizedWinRate! }));
  const maps = picks.map((m) => outdraftMap(m, overall)).filter((m) => m !== null);
  const ids = [...new Set(maps.flatMap((m) => m.pool))].sort((a, b) => a - b);

  return okResponse(await outdraftView({ rank: rank.slug, maps, ids, vs: outdraftEdges(ids, (id) => reader([id])) }, q.get('lang')), 21_600);
}
