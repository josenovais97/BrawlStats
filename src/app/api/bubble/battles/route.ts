import type { NextRequest } from 'next/server';

import { brawlerIconUrl, getGameModeMap, getMaps, modeLabel, rankedTierIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getBattleLog } from '@/lib/bs-api';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { type BattleGame, battleFromLog, mergeBattles } from '@/lib/bubble-battles';
import { isOptedOut } from '@/lib/opted-out';
import { RANK_ELO_FLOORS } from '@/lib/ranked-elo';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { getStoredBattles } from '@/lib/stats';
import { normalizeTag } from '@/lib/tags';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';

/**
 * Battle History for the Bubble app (2026-12-10).
 *
 * GET ?tags=<tag,tag,...>&lang= (the player and their friends) -> for each, the
 * last games with everything known about them: both teams, who banned what,
 * kills, deaths, damage, healing and the Star Player. The live battle log
 * first (25 battles, Ranked and trophies), then the Ranked games the sampler
 * kept before those, about two weeks back. Names, faces, mode and map art come
 * once, beside the games, in the app's language.
 *
 * Nothing is stored here. The phone keeps what it has been given, so its
 * history grows past what either source holds. Opted-out players are never
 * answered for, and appear in other people's games as a brawler with no name.
 */
export const dynamic = 'force-dynamic';

const MAX_TAGS = 6;
const MAX_GAMES = 120;

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const tags = [
    ...new Set(
      (q.get('tags') ?? '')
        .split(',')
        .map((t) => normalizeTag(t))
        .filter((t): t is string => Boolean(t) && !isOptedOut(t)),
    ),
  ].slice(0, MAX_TAGS);
  if (tags.length === 0) return Response.json({ error: 'no tags' }, { status: 400 });

  const [name, modeMeta, art, maps, games] = await Promise.all([
    appNames(q.get('lang')),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getMaps().catch(() => [] as BAMap[]),
    Promise.all(
      tags.map(async (tag) => {
        const [live, stored] = await Promise.all([
          getBattleLog(tag)
            .then((r) => r.items.map((e) => battleFromLog(e, tag, isOptedOut)).filter((g): g is BattleGame => g !== null))
            .catch(() => null),
          getStoredBattles(tag, MAX_GAMES),
        ]);
        return [tag, live === null && stored.length === 0 ? null : mergeBattles(live ?? [], stored, MAX_GAMES)] as const;
      }),
    ),
  ]);

  const all = games.flatMap(([, list]) => list ?? []);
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

  return okResponse(
    {
      // null: the log could not be read and nothing is stored, so keep what the phone has.
      players: Object.fromEntries(games),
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
    },
    60,
  );
}

/** "MYTHIC II" -> "Mythic II". */
function titled(rank: string | undefined): string | null {
  return rank ? rank.replace(/^([A-Z])([A-Z]*)/, (_all, a: string, b: string) => a + b.toLowerCase()) : null;
}

function absolute(url: string | null | undefined): string | null {
  if (!url) return null;
  return url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`;
}
