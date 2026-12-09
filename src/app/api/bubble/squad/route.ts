import type { NextRequest } from 'next/server';

import { isOptedOut } from '@/lib/opted-out';
import { seasonPair } from '@/lib/player-season-data';
import { okResponse } from '@/lib/route-helpers';
import { getSquadSeason } from '@/lib/stats';
import { normalizeTag } from '@/lib/tags';

/**
 * The squad's whole Ranked season for the Bubble app (2026-12-09, owner: "on
 * squad, i want to see whole season not just this week").
 *
 * GET ?tags=<tag,tag,...> (the player and up to five friends) → the running
 * season's dates and, for each tag the sampler follows, its Ranked games,
 * wins, kills and deaths since the season began (lib/stats getSquadSeason).
 * The phone keeps only what it saw itself (Tally, from the day a friend was
 * added), so the app shows whichever count is larger. Tags the server has no
 * games for, and opted-out players, are simply absent.
 */
export const dynamic = 'force-dynamic';

const MAX = 6;

export async function GET(request: NextRequest) {
  const tags = [
    ...new Set(
      (request.nextUrl.searchParams.get('tags') ?? '')
        .split(',')
        .map((t) => normalizeTag(t))
        .filter((t): t is string => Boolean(t) && !isOptedOut(t as string)),
    ),
  ].slice(0, MAX);
  if (tags.length === 0) return Response.json({ error: 'no tags' }, { status: 400 });
  const season = (await seasonPair()).now;
  if (!season) return okResponse({ season: null, players: {} }, 600);
  const rows = await getSquadSeason(tags, season.from, season.to);
  return okResponse({ season: { number: season.number, from: season.from, to: season.to }, players: Object.fromEntries(rows) }, 900);
}
