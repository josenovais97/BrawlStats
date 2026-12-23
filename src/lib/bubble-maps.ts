import 'server-only';

import { brawlerIconUrl, getGameModeMap, getMaps, modeLabel } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { bansAt } from '@/lib/bubble-bans';
import { bubbleGameNames } from '@/lib/bubble-game-names';
import { BUBBLE_LANGS } from '@/lib/bubble-langs';
import { nameKey } from '@/lib/game-l10n';
import { bracketIconUrl, RANK_BRACKETS, type RankBracket } from '@/lib/rank-brackets';
import type { RankKey } from '@/lib/ranked-numbers';
import { SITE_URL } from '@/lib/site';
import { getBracketMapPicks, getRankedComps } from '@/lib/stats';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';

/** How much of each list a map carries: what fits a phone's screen, and the bans that may take some of it. */
const PICKS = 15;
const BANS = 8;
const TRIOS = 5;

/**
 * The languages whose map names the game prints in the letters the draft
 * reader can draw (Lilita One). The others are read by the plate's colour and
 * one tap on the map.
 */
const DRAWN = BUBBLE_LANGS.filter((l) => !['en', 'ru', 'zh-Hans', 'zh-Hant', 'ja', 'ko', 'vi', 'th', 'ar', 'he'].includes(l.code));

const absolute = (url: string | null | undefined) => (!url ? null : url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`);

/** A map's name in each of those languages, once each, as the game writes it. */
export function writtenNames(english: string, dictionaries: readonly Record<string, string>[]): string[] {
  const key = nameKey(english);
  return [...new Set(dictionaries.map((d) => d[key]).filter((n): n is string => !!n && n !== english))];
}

/**
 * Every Ranked map at one rank (Bubble 2.5): its best picks, who gets banned
 * there and the trios that win, in the app's language; and each map's name in
 * the game's other languages, for the draft reader. Null without data.
 */
export async function mapGuide(bracket: RankBracket, lang: string | null) {
  const picks = await getBracketMapPicks(bracket.id, 60).catch(() => []);
  if (picks.length === 0) return null;
  // One after another where they are heavy: each is a cached read (see api/bubble/tiers).
  const bans = await bansAt(bracket.slug as RankKey).catch(() => null);
  const comps = await getRankedComps(8, bracket.id).catch(() => ({ maps: [], modes: [] }));
  const [name, modeMeta, art, mapMeta, written] = await Promise.all([
    appNames(lang),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getMaps().catch(() => [] as BAMap[]),
    Promise.all(DRAWN.map((l) => bubbleGameNames(l).catch(() => ({}) as Record<string, string>))),
  ]);
  const pictures = new Map(mapMeta.map((m) => [nameKey(m.name), m.imageUrl]));
  const maps = picks.map((m) => ({
    m: m.mode,
    k: m.mapName,
    n: name(m.mapName),
    i: absolute(pictures.get(nameKey(m.mapName))),
    // Brawler, win rate here in tenths of a percent, games.
    p: m.picks.filter((p) => art.has(p.brawlerId)).slice(0, PICKS).map((p) => [p.brawlerId, Math.round(p.score * 1000), p.decidedSampleSize]),
    // Brawler, share of games banned in tenths of a percent.
    b: (bans?.maps[m.mapName]?.bans ?? []).slice(0, BANS).map(([id, rate]) => [id, Math.round(rate * 1000)]),
    // The three, their win rate in tenths of a percent, games.
    t: (comps.maps.find((c) => c.mode === m.mode && c.mapName === m.mapName)?.comps ?? [])
      .slice(0, TRIOS)
      .map((c) => [...c.brawlerIds, Math.round(c.winRate * 1000), c.battles]),
    x: writtenNames(m.mapName, written),
  }));
  const ids = new Set(maps.flatMap((m) => [...m.p.map((p) => p[0]), ...m.b.map((b) => b[0]), ...m.t.flatMap((t) => t.slice(0, 3))]));
  return {
    rank: bracket.slug,
    ranks: RANK_BRACKETS.map((r) => ({ slug: r.slug, n: localRank(r.icon, name), i: absolute(bracketIconUrl(r)) })),
    modes: Object.fromEntries(
      [...new Set(maps.map((m) => m.m))].map((m) => {
        const meta = modeMeta.get(m.toLowerCase());
        return [m, { n: name(modeLabel(modeMeta, m)), i: absolute(meta?.imageUrl), c: meta?.color ?? null }];
      }),
    ),
    maps,
    brawlers: [...ids].map((id) => ({ id, n: name(art.get(id)?.name ?? ''), i: absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)) })),
  };
}
