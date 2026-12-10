import type { NextRequest } from 'next/server';

import { brawlerIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getPlayer } from '@/lib/bs-api';
import { appNames } from '@/lib/bubble-app-l10n';
import { type CoachGame, parseCoachGame } from '@/lib/coach';
import { coachGames } from '@/lib/coach-data';
import { isOptedOut } from '@/lib/opted-out';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';
import { normalizeTag } from '@/lib/tags';
import type { BABrawler } from '@/types/brawlapi';
import type { BSPlayerBrawler } from '@/types/brawlstars';

/**
 * The coach in the Bubble app's Battle History (1.51, 2026-12-10).
 *
 * GET ?tag=&lang=&g=<game>&g=<game>... (lib/coach `parseCoachGame`, up to 12)
 * -> for each game, in order: the draft's chance, what the player could have
 * picked instead from the brawlers they own and why, the enemy pick hardest on
 * theirs, and the one worth banning. Null for a game it cannot read.
 *
 * The app sends the games because its history is longer than the game's own
 * log and than what the sampler keeps. They are the games /api/bubble/battles
 * gave it: brawlers and a map, nobody's name. Nothing is stored here.
 */
export const dynamic = 'force-dynamic';

const MAX_GAMES = 12;
/** From Mythic a Ranked brawler has to be power 11; anywhere else one nearly there will do. */
const MYTHIC = 13;

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const tag = normalizeTag(q.get('tag'));
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400 });
  if (isOptedOut(tag)) return Response.json({ error: 'not found' }, { status: 404 });
  const asked = q.getAll('g').slice(0, MAX_GAMES).map(parseCoachGame);
  const games = asked.filter((g): g is CoachGame => g !== null);
  if (games.length === 0) return Response.json({ error: 'no games' }, { status: 400 });

  const [player, name, art] = await Promise.all([
    getPlayer(tag).catch(() => null),
    appNames(q.get('lang')),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
  ]);
  // Without the roster any brawler could be named, owned or not, so the app asks again later.
  if (!player) return Response.json({ error: 'player' }, { status: 503 });

  const at = (power: number) => new Set(player.brawlers.filter((b: BSPlayerBrawler) => b.power >= power).map((b) => b.id));
  const ready = { mythic: at(11), rest: at(9) };
  const reads = await coachGames(games, (g) => (g.tier >= MYTHIC ? ready.mythic : ready.rest)).catch(() => null);
  if (!reads) return Response.json({ error: 'data' }, { status: 503 });

  const byGame = new Map(games.map((g, i) => [g, reads[i]]));
  const named = new Set(reads.flatMap((r) => r?.better.map((p) => p.id) ?? []));
  return okResponse(
    {
      games: asked.map((g) => (g ? (byGame.get(g) ?? null) : null)),
      brawlers: Object.fromEntries(
        [...named].map((id) => [id, { n: name(art.get(id)?.name ?? ''), i: absolute(art.get(id)?.imageUrl ?? brawlerIconUrl(id)) }]),
      ),
    },
    300,
  );
}

function absolute(url: string): string {
  return url.startsWith('http') ? url : `${SITE_URL}${url.startsWith('/') ? '' : '/'}${url}`;
}
