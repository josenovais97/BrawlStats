import type { NextRequest } from 'next/server';

import { brawlerIconUrl, getGameModeMap, modeLabel, playerIconUrl, rankedTierIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getBattleLog, getPlayer } from '@/lib/bs-api';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { combatFromLog } from '@/lib/combat';
import { RANK_ELO_FLOORS, rankProgress, winsToElo, winsToNext } from '@/lib/ranked-elo';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { getRankedEloRates } from '@/lib/stats';
import { normalizeTag } from '@/lib/tags';
import type { BABrawler, BAGameMode } from '@/types/brawlapi';
import { lastBubble, rememberBubble } from '@/lib/bubble-last';
import { shortLink, supporterProfile } from '@/lib/bubble-supporter';
import { kudosSummary } from '@/lib/profile-kudos';
import { profileViews } from '@/lib/profile-views';
import { toApiError } from '@/lib/errors';

/**
 * One player's Ranked standing for the Bubble app (1.40): the "My rank"
 * widget, the rank-up notification and the Sunday recap.
 *
 * Rank, elo, progress to the next rank and "≈ N wins" (lib/ranked-elo), the
 * rank badge, and the Ranked games still in the battle log, so the app can
 * keep its own week of results. Deliberately NOT a profile lookup: it does
 * not call recordLookup, which would restart the elo-per-win pairing for this
 * player on every hourly call.
 */

export const dynamic = 'force-dynamic';

const RANKED_MODE_KEYS = ['gemGrab', 'brawlBall', 'heist', 'bounty', 'hotZone', 'knockout'];
const RANKED = new Set(['soloRanked', 'teamRanked']);

export async function GET(request: NextRequest) {
  const params = request.nextUrl.searchParams;
  const tag = normalizeTag(params.get('tag'));
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400 });

  let failure: unknown = null;
  const [player, log, rates, name, modeMeta, art, supporter, views, kudos] = await Promise.all([
    getPlayer(tag).catch((err) => {
      failure = err;
      return null;
    }),
    getBattleLog(tag)
      .then((r) => r.items)
      .catch(() => []),
    getRankedEloRates().catch(() => ({})),
    appNames(params.get('lang')),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    // 1.47: a friend's app draws a Bubble Supporter's name in gold.
    supporterProfile(tag).catch(() => null),
    // 1.47: "Profile views this week" on Home (lib/profile-views).
    profileViews(tag).catch(() => null),
    // 2026-12-02: kudos visitors gave the gold profile (lib/profile-kudos).
    kudosSummary(tag).catch(() => null),
  ]);
  if (!player) {
    // During an outage, the last good answer (see lib/bubble-last), so the
    // My rank widget keeps the rank instead of asking for a tag.
    const code = failure ? toApiError(failure).code : 'unknown';
    if (code !== 'notFound' && code !== 'invalidTag') {
      const last = await lastBubble<Record<string, unknown>>('me', tag);
      if (last) return Response.json({ ...last, stale: true }, { headers: { 'cache-control': 'no-store' } });
    }
    return Response.json({ error: 'not found' }, { status: 404 });
  }

  const progress = rankProgress(player.rankedElo ?? null);
  const rankIndex = progress ? RANK_ELO_FLOORS.findIndex(([n]) => n === progress.rank.toUpperCase()) : -1;
  const me = `#${tag}`;

  const seen = new Map<number, string>();
  const games = log
    .filter((e) => RANKED.has(e.battle.type ?? '') && (e.battle.result === 'victory' || e.battle.result === 'defeat'))
    .map((e) => {
      const teams = e.battle.teams ?? [];
      const mine = teams.flat().find((p) => normalizeTag(p.tag) === tag);
      // 2026-12-02: the other team's brawlers, for "your nemesis" (the app's Rivals).
      const foes = teams
        .filter((team) => !team.some((p) => normalizeTag(p.tag) === tag))
        .flat()
        .map((p) => p.brawler?.id)
        .filter((id): id is number => typeof id === 'number');
      for (const p of teams.flat()) if (p.brawler?.id && p.brawler.name) seen.set(p.brawler.id, p.brawler.name);
      return {
        t: e.battleTime,
        win: e.battle.result === 'victory',
        star: e.battle.starPlayer?.tag?.toUpperCase() === me,
        brawler: mine?.brawler?.name ? name(mine.brawler.name) : null,
        // 1.42: the mode, for the squad feed's "best in Heist" award.
        mode: e.event?.mode ?? e.battle.mode ?? null,
        // 1.45: the brawler's id for its face, the map, and the player's own
        // kills, deaths and damage (the log carries them since November).
        bid: mine?.brawler?.id ?? null,
        map: e.event?.map ? name(e.event.map) : null,
        // 2026-12-02: the map's English name, as the bubble panel keys maps.
        mk: e.event?.map ?? null,
        foes,
        // 2026-12-09: the player's rank tier then (1-22, as the battle log puts
        // it in a Ranked brawler's trophies). From Mythic I (13) a Ranked match
        // is a best of three, so the app groups those games into sets.
        rk: typeof mine?.brawler?.trophies === 'number' && mine.brawler.trophies >= 1 && mine.brawler.trophies <= 22 ? mine.brawler.trophies : null,
        ...gameNumbers(e, tag),
      };
    });
  // Each mode's name in the app's language, once rather than per game. Every
  // Ranked mode, played lately or not: a weekly quest can ask for any of them
  // ("Win in hotZone" until 2026-11-25).
  const modes = Object.fromEntries(
    [...new Set([...RANKED_MODE_KEYS, ...games.map((g) => g.mode).filter((m): m is string => !!m)])].map((m) => [m, name(modeLabel(modeMeta, m))]),
  );

  const icon = absolute(playerIconUrl(player.icon?.id));
  // 1.45: faces and mode art for the games above, once each.
  const icons = Object.fromEntries(
    [...new Set([...games.map((g) => g.bid), ...games.flatMap((g) => g.foes)].filter((id): id is number => id !== null))].map((id) => [
      id,
      absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)),
    ]),
  );
  // 2026-12-02: every brawler in those games by id, in the app's language (the nemesis line).
  const bnames = Object.fromEntries([...seen].map(([id, english]) => [id, name(english)]));
  const modeIcons = Object.fromEntries(Object.keys(modes).map((m) => [m, absolute(modeMeta.get(m.toLowerCase())?.imageUrl ?? null)]));

  const body = {
      tag,
      name: player.name,
      iconUrl: icon,
      elo: player.rankedElo ?? null,
      rank: localRank(progress?.rank, name),
      rankIndex,
      rankIcon: rankIndex >= 0 ? absolute(rankedTierIconUrl(rankIndex + 1)) : null,
      next: localRank(progress?.next, name),
      toNext: progress?.toNext ?? null,
      share: progress?.share ?? null,
      winsToNext: winsToNext(progress, rates),
      // 2026-12-17: straight wins to reach each rank (0-21, null when unknown), for the season goal.
      winsTo: RANK_ELO_FLOORS.map(([, floor]) => (player.rankedElo != null ? winsToElo(player.rankedElo, floor, rates) : null)),
      // And every rank's name in the app's language, for the goal picker.
      rankNames: RANK_ELO_FLOORS.map(([rank]) => localRank(rank, name)),
      recent: {
        games: games.length,
        wins: games.filter((g) => g.win).length,
        losses: games.filter((g) => !g.win).length,
        stars: games.filter((g) => g.star).length,
      },
      games,
      modes,
      icons,
      bnames,
      modeIcons,
      supporter: supporter != null,
      // 1.51: the ring they wear, for their picture in friends' apps.
      ring: supporter?.ring ?? null,
      // 2026-12-02: the short profile link, for the app's Settings.
      link: supporter?.slug ? shortLink(supporter.slug) : null,
      views,
      kudos,
  };
  rememberBubble('me', tag, body).catch(() => {
    /* A lost copy only matters during the next outage. */
  });
  return okResponse(body, 600);
}

/** k, d and dmg of the player's own game, or nothing for an older one. */
function gameNumbers(entry: Parameters<typeof combatFromLog>[0], tag: string): { k?: number; d?: number; dmg?: number } {
  const c = combatFromLog(entry, tag);
  return c ? { k: c.kills, d: c.deaths, dmg: c.damage } : {};
}

function absolute(url: string | null): string | null {
  if (!url) return null;
  return url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`;
}
