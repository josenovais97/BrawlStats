import { brawlerIconUrl, getGameModeMap, getMaps, modeLabel, rankedTierIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import type { BattleGame } from '@/lib/bubble-battles';
import { RANK_ELO_FLOORS } from '@/lib/ranked-elo';
import { SITE_URL } from '@/lib/site';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';

/**
 * The names and pictures Battle History needs beside a list of games
 * (brawlers, modes, maps, ranks), in the app's language. Shared by
 * /api/bubble/battles and the Supporters' archive, /api/bubble/kept.
 */
export interface BattleMeta {
  brawlers: Record<string, { n: string; i: string | null }>;
  modes: Record<string, { n: string; i: string | null; c: string | null }>;
  maps: Record<string, { n: string; i: string | null }>;
  ranks: Record<string, { n: string | null; i: string | null }>;
}

export async function battleMeta(all: readonly BattleGame[], lang: string | null): Promise<BattleMeta> {
  const [name, modeMeta, art, maps] = await Promise.all([
    appNames(lang),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getMaps().catch(() => [] as BAMap[]),
  ]);
  const brawlers = new Set<number>();
  const modes = new Set<string>();
  const mapKeys = new Set<string>();
  const tiers = new Set<number>();
  for (const g of all) {
    for (const p of [...g.mine, ...g.foes]) {
      brawlers.add(p.b);
      if (p.x) brawlers.add(p.x);
      if (g.kind === 'R' && p.r && p.r <= 22) tiers.add(p.r);
    }
    for (const id of [...(g.bans?.mine ?? []), ...(g.bans?.foes ?? []), ...(g.bans?.both ?? [])]) brawlers.add(id);
    if (g.m) modes.add(g.m);
    if (g.mk) mapKeys.add(g.mk);
  }
  // By letters and digits only: the two sources write "Belle's Rock" with different apostrophes.
  const key = (n: string) => n.toLowerCase().replace(/[^a-z0-9]/g, '');
  const mapBy = new Map(maps.map((m) => [key(m.name), m]));
  return {
    brawlers: Object.fromEntries(
      [...brawlers].map((id) => [id, { n: name(art.get(id)?.name ?? ''), i: absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)) }]),
    ),
    modes: Object.fromEntries(
      [...modes].map((m) => {
        const meta = modeMeta.get(m.toLowerCase());
        return [m, { n: name(modeLabel(modeMeta, m)), i: absolute(meta?.imageUrl ?? null), c: meta?.color ?? null }];
      }),
    ),
    maps: Object.fromEntries([...mapKeys].map((m) => [m, { n: name(m), i: absolute(mapBy.get(key(m))?.imageUrl ?? null) }])),
    ranks: Object.fromEntries(
      [...tiers].map((r) => [r, { n: localRank(titled(RANK_ELO_FLOORS[r - 1]?.[0]), name), i: absolute(rankedTierIconUrl(r)) }]),
    ),
  };
}

/** "MYTHIC II" -> "Mythic II". */
function titled(rank: string | undefined): string | null {
  return rank ? rank.replace(/^([A-Z])([A-Z]*)/, (_all, a: string, b: string) => a + b.toLowerCase()) : null;
}

function absolute(url: string | null | undefined): string | null {
  if (!url) return null;
  return url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`;
}
