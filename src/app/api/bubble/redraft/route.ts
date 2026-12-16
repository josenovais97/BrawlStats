import type { NextRequest } from 'next/server';

import { brawlerIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getPlayer } from '@/lib/bs-api';
import { appNames } from '@/lib/bubble-app-l10n';
import { parseCoachGame } from '@/lib/coach';
import { readyFor, redraft } from '@/lib/coach-data';
import { isOptedOut } from '@/lib/opted-out';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { normalizeTag } from '@/lib/tags';
import type { BABrawler } from '@/types/brawlapi';

/**
 * Redraft a loss in the Bubble app (2.2, 2026-12-16).
 *
 * GET ?tag=&lang=&g=<game> (one game, written as for /api/bubble/coach) -> the
 * draft's chance as it was and, for each of the player's three, the chance
 * with every brawler that was free. Everything in one answer, so trying a
 * brawler on the phone waits for nothing. Nothing is stored here.
 */
export const dynamic = 'force-dynamic';

const absolute = (url: string) => (url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`);

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const tag = normalizeTag(q.get('tag'));
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400 });
  if (isOptedOut(tag)) return Response.json({ error: 'not found' }, { status: 404 });
  const game = parseCoachGame(q.get('g') ?? '');
  if (!game) return Response.json({ error: 'no game' }, { status: 400 });

  const [player, name, art] = await Promise.all([
    getPlayer(tag).catch(() => null),
    appNames(q.get('lang')),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
  ]);
  // Without the roster the player's own place could hold brawlers they do not have.
  if (!player) return Response.json({ error: 'player' }, { status: 503 });
  const read = await redraft(game, readyFor(player.brawlers)(game)).catch(() => null);
  if (!read) return Response.json({ error: 'no data' }, { status: 404 });

  // A brawler newer than the catalog has no name to show.
  const known = (id: number) => Boolean(art.get(id)?.name);
  const slots = read.slots.map((s) => ({ ...s, tries: s.tries.filter((t) => known(t.id)) }));
  const ids = new Set([...game.mine, ...game.theirs, ...game.bans, ...slots.flatMap((s) => s.tries.map((t) => t.id))]);
  return okResponse(
    {
      chance: read.chance,
      slots,
      theirs: game.theirs,
      brawlers: [...ids].map((id) => ({ id, n: name(art.get(id)?.name ?? ''), i: absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)) })),
    },
    3_600,
  );
}
