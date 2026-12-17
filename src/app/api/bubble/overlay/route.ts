import type { NextRequest } from 'next/server';

import { rankedTierIconUrl } from '@/lib/brawlapi';
import { getBattleLog, getPlayer } from '@/lib/bs-api';
import { appNames, localRank } from '@/lib/bubble-app-l10n';
import { supporterProfile } from '@/lib/bubble-supporter';
import { isOptedOut } from '@/lib/opted-out';
import { RANK_ELO_FLOORS, rankProgress } from '@/lib/ranked-elo';
import { SITE_URL } from '@/lib/site';
import type { OverlayData } from '@/lib/stream-overlay';
import { normalizeTag } from '@/lib/tags';

/**
 * The stream overlay's data (2026-12-17, page /bubble/overlay): rank, elo and
 * the last Ranked games of one player, in the overlay's language.
 *
 * An OBS browser source asks once a minute for the whole stream, so each
 * answer is kept a minute per player and language, and the requests for one
 * player while it is being fetched share that fetch. Two upstream calls a
 * minute per streamer at most, whatever the page does.
 */

export const dynamic = 'force-dynamic';

const RANKED = new Set(['soloRanked', 'teamRanked']);
const KEEP_MS = 60_000;
const MAX_KEPT = 500;
const kept = new Map<string, { at: number; body: Promise<OverlayData | null> }>();

function absolute(url: string | null): string | null {
  if (!url) return null;
  return url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`;
}

async function load(tag: string, lang: string | null): Promise<OverlayData | null> {
  const [player, log, name, supporter] = await Promise.all([
    getPlayer(tag).catch(() => null),
    getBattleLog(tag)
      .then((r) => r.items)
      .catch(() => []),
    appNames(lang),
    supporterProfile(tag).catch(() => null),
  ]);
  if (!player) return null;
  const progress = rankProgress(player.rankedElo ?? null);
  const index = progress ? RANK_ELO_FLOORS.findIndex(([n]) => n === progress.rank.toUpperCase()) : -1;
  return {
    name: player.name,
    elo: player.rankedElo ?? null,
    rank: localRank(progress?.rank, name),
    rankIcon: index >= 0 ? absolute(rankedTierIconUrl(index + 1)) : null,
    next: localRank(progress?.next, name),
    nextIcon: index >= 0 && index + 1 < RANK_ELO_FLOORS.length ? absolute(rankedTierIconUrl(index + 2)) : null,
    share: progress?.share ?? null,
    supporter: supporter != null,
    games: log
      .filter((e) => RANKED.has(e.battle.type ?? '') && (e.battle.result === 'victory' || e.battle.result === 'defeat'))
      .map((e) => ({ t: e.battleTime, win: e.battle.result === 'victory' })),
  };
}

export async function GET(request: NextRequest) {
  const params = request.nextUrl.searchParams;
  const tag = normalizeTag(params.get('tag'));
  if (!tag || isOptedOut(tag)) return Response.json({ error: 'not found' }, { status: 404 });
  const lang = (params.get('lang') ?? '').slice(0, 8) || null;

  const key = `${tag}|${lang ?? ''}`;
  const now = Date.now();
  let entry = kept.get(key);
  if (!entry || now - entry.at > KEEP_MS) {
    entry = { at: now, body: load(tag, lang) };
    kept.set(key, entry);
    // Oldest first out, so the map stays small.
    if (kept.size > MAX_KEPT) kept.delete(kept.keys().next().value as string);
    // A failure is not kept for the full minute.
    entry.body.then((b) => {
      if (b === null) kept.delete(key);
    }, () => kept.delete(key));
  }
  const body = await entry.body.catch(() => null);
  if (!body) return Response.json({ error: 'not found' }, { status: 404, headers: { 'cache-control': 'no-store' } });
  return Response.json(body, { headers: { 'cache-control': 'public, max-age=30' } });
}
