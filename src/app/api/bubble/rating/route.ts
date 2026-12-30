import type { NextRequest } from 'next/server';

import { brawlerIconUrl, rankedTierIconUrl } from '@/lib/brawlapi';
import { brawlerArt, fullBodyArt } from '@/lib/brawler-art';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getPlayer } from '@/lib/bs-api';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { lastBubble, rememberBubble } from '@/lib/bubble-last';
import { supporterProfile } from '@/lib/bubble-supporter';
import { toApiError } from '@/lib/errors';
import { isOptedOut } from '@/lib/opted-out';
import { RATING_DAYS, RATING_STATS, rate } from '@/lib/player-rating';
import { getRatingScale, playerSums } from '@/lib/player-rating-data';
import { RANK_ELO_FLOORS, rankProgress } from '@/lib/ranked-elo';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { followPlayer } from '@/lib/stats';
import { normalizeTag } from '@/lib/tags';
import type { BABrawler } from '@/types/brawlapi';

/**
 * The Player Card for the Bubble app (2.0): an overall rating, six stats each
 * placed among every Ranked player with enough games, and what the card is
 * drawn with (lib/player-rating). Works for any tag, so friends have cards too.
 *
 * `card: null` is a player with too few Ranked games; the app then says so. A
 * Supporter's card takes their profile's theme and cover brawler, which the
 * app already sends (lib/bubble-supporter).
 *
 * `since` (YYYY-MM-DD, 2.7.1) is a comparison's: the card counts only the days
 * from then, the other card's first day (`card.from`), so two friends who play
 * together are measured on the same games. Such a card is not kept as the
 * player's last one.
 */

export const dynamic = 'force-dynamic';

const absolute = (url: string | null) => (!url || url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`);

export async function GET(request: NextRequest) {
  const params = request.nextUrl.searchParams;
  const tag = normalizeTag(params.get('tag'));
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400 });
  if (isOptedOut(tag)) return Response.json({ error: 'not found' }, { status: 404 });

  let failure: unknown = null;
  const [player, stored, name, meta, supporter] = await Promise.all([
    getPlayer(tag).catch((err) => {
      failure = err;
      return null;
    }),
    getRatingScale(),
    appNames(params.get('lang')),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    supporterProfile(tag).catch(() => null),
  ]);
  if (!player || !stored) {
    const code = failure ? toApiError(failure).code : 'unknown';
    if (code === 'notFound' || code === 'invalidTag') return Response.json({ error: 'not found' }, { status: 404 });
    const last = await lastBubble<{ card?: { basis?: string } | null }>('rating', tag);
    // Cards kept from before 2026-12-29 can be from normal battles: those are not shown.
    if (last) return Response.json({ ...last, card: last.card?.basis === 'log' ? null : last.card, stale: true }, { headers: { 'cache-control': 'no-store' } });
    return Response.json({ error: 'unavailable' }, { status: 503 });
  }

  const progress = rankProgress(player.rankedElo ?? null);
  const rankIndex = progress ? RANK_ELO_FLOORS.findIndex(([n]) => n === progress.rank.toUpperCase()) : -1;
  const since = params.get('since');
  const mine = await playerSums(tag, stored.average, since);
  const rating = mine ? rate(mine.sums, stored.scale, progress?.elo ?? null) : null;

  // The brawler on the card: a Supporter's own pick, else the most played one
  // here, else the one with the most trophies. Drawn in the skin they wear.
  const top = [...player.brawlers].sort((a, b) => b.trophies - a.trophies)[0]?.id ?? null;
  // `b` is the app's own pick for its own player: a Supporter whose badge is
  // hidden is not known here. Only a brawler the account has.
  const picked = Number(params.get('b'));
  const faceId = player.brawlers.find((b) => b.id === picked)?.id ?? supporter?.cover ?? mine?.main ?? top;
  const owned = player.brawlers.find((b) => b.id === faceId);
  const english = owned?.name ?? (faceId !== null ? meta.get(faceId)?.name : null) ?? null;
  const art =
    faceId === null
      ? null
      : owned
        ? ((await brawlerArt([owned], meta).catch(() => new Map<number, string>())).get(faceId) ?? null)
        : await fullBodyArt(faceId, english ?? '').catch(() => null);

  // "Gold" from "Gold I", in the reader's language.
  const rankName = (rank: number) => {
    const first = RANK_ELO_FLOORS[rank * 3][0].replace(/ I$/, '');
    return localRank(first.charAt(0) + first.slice(1).toLowerCase(), name);
  };
  const body = {
    tag,
    name: player.name,
    rank: localRank(progress?.rank, name),
    rankIndex,
    rankIcon: rankIndex >= 0 ? absolute(rankedTierIconUrl(rankIndex + 1)) : null,
    brawler: faceId === null ? null : { id: faceId, name: english ? name(english) : null, art: absolute(art), icon: absolute(brawlerIconUrl(faceId)) },
    supporter: supporter !== null,
    theme: supporter?.theme ?? null,
    // How many players the stats are placed among, and how far back they look.
    players: stored.scale.players,
    days: since && mine?.from ? Math.max(1, Math.round((Date.now() - Date.parse(`${mine.from}T00:00:00Z`)) / 86_400_000) + 1) : RATING_DAYS,
    card:
      rating && mine
        ? {
            overall: rating.overall,
            // 2: the rank sets the range (2026-12-16). Overalls from before do not compare, so the app starts its line again.
            v: 2,
            band: {
              from: rating.band.from,
              to: rating.band.to,
              rank: rankName(rating.band.rank),
              // The next rank, and where its cards start.
              next: rating.band.rank < 7 ? { rank: rankName(rating.band.rank + 1), from: rating.band.to + 1, icon: absolute(rankedTierIconUrl((rating.band.rank + 1) * 3 + 1)) } : null,
            },
            type: rating.type,
            games: mine.sums.games,
            basis: 'ranked',
            // The first day with a game in this card; with `since`, the day asked for or later.
            from: mine.from,
            // s is the score on the card, t the share of players at or above it ("Top 12%").
            stats: RATING_STATS.map((k) => ({ k, s: rating.stats[k].score, t: Math.max(1, Math.round((1 - rating.stats[k].place) * 100)) })),
          }
        : null,
  };
  if (!since) {
    rememberBubble('rating', tag, body).catch(() => {
      /* A lost copy only matters during the next outage. */
    });
  }
  // A card someone opened is a player worth following: four weeks next time (lib/stats followPlayer).
  followPlayer({
    tag,
    name: player.name,
    trophies: player.trophies,
    iconId: player.icon?.id,
    rankedElo: player.rankedElo,
    rankedRankName: player.rankedRankName,
    highestRankedElo: player.highestAllTimeRankedElo,
    highestRankedRankName: player.highestAllTimeRankedRankName,
  }).catch(() => {
    /* Never let following fail the card. */
  });
  return okResponse(body, 600);
}
