import type { NextRequest } from 'next/server';

import { brawlerIconUrl, getGameModeMap, getMaps, modeLabel } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { OUTDRAFT_RANKS, outdraftEdges, outdraftMap } from '@/lib/outdraft';
import { bracketIconUrl } from '@/lib/rank-brackets';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { getBracketMapPicks, getBracketRoster, getPairingReader } from '@/lib/stats';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';

/**
 * GET /api/bubble/outdraft?rank=mythic|legendary|masters&lang= — everything
 * "Outdraft the Bubble" needs at one rank (Bubble 2.1, lib/outdraft). The same
 * bytes for every player, so the edge answers nearly all of them, and the
 * phone keeps its copy for a day.
 */
export const dynamic = 'force-dynamic';

const absolute = (url: string | null | undefined) => (!url ? null : url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`);

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const rank = OUTDRAFT_RANKS.find((r) => r.slug === q.get('rank')) ?? OUTDRAFT_RANKS[0];
  const [name, modeMeta, art, mapMeta, picks, roster, reader] = await Promise.all([
    appNames(q.get('lang')),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getMaps().catch(() => [] as BAMap[]),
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

  // By letters and digits only: the two sources write "Belle's Rock" with different apostrophes.
  const key = (n: string) => n.toLowerCase().replace(/[^a-z0-9]/g, '');
  const pictures = new Map(mapMeta.map((m) => [key(m.name), m.imageUrl]));
  return okResponse(
    {
      rank: rank.slug,
      // Every opponent, in the app's language, for the screen they are chosen on.
      ranks: OUTDRAFT_RANKS.map((r) => ({ slug: r.slug, n: localRank(r.icon, name), i: absolute(bracketIconUrl(r)) })),
      modes: Object.fromEntries(
        [...new Set(maps.map((m) => m.m))].map((m) => {
          const meta = modeMeta.get(m.toLowerCase());
          return [m, { n: name(modeLabel(modeMeta, m)), i: absolute(meta?.imageUrl), c: meta?.color ?? null }];
        }),
      ),
      maps: maps.map((m) => ({ ...m, n: name(m.k), i: absolute(pictures.get(key(m.k))) })),
      brawlers: ids.map((id) => ({ id, n: name(art.get(id)?.name ?? ''), i: absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)) })),
      vs: outdraftEdges(ids, (id) => reader([id])),
    },
    21_600,
  );
}
