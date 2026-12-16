import 'server-only';

import { brawlerIconUrl, getGameModeMap, getMaps, modeLabel } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { OUTDRAFT_RANKS, type OutdraftMap } from '@/lib/outdraft';
import { bracketIconUrl } from '@/lib/rank-brackets';
import { SITE_URL } from '@/lib/site';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';

const absolute = (url: string | null | undefined) => (!url ? null : url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`);

/**
 * Boards as the app reads them (Outdraft.parse), in its language: names and
 * pictures put to the ids. The free Outdraft and the weekly one answer alike.
 */
export async function outdraftView(
  { rank, maps, ids, vs }: { rank: string; maps: OutdraftMap[]; ids: number[]; vs: number[][] },
  lang: string | null,
) {
  const [name, modeMeta, art, mapMeta] = await Promise.all([
    appNames(lang),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getMaps().catch(() => [] as BAMap[]),
  ]);
  // By letters and digits only: the two sources write "Belle's Rock" with different apostrophes.
  const key = (n: string) => n.toLowerCase().replace(/[^a-z0-9]/g, '');
  const pictures = new Map(mapMeta.map((m) => [key(m.name), m.imageUrl]));
  return {
    rank,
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
    vs,
  };
}
