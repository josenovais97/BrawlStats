import type { NextRequest } from 'next/server';

import { bracketBySlug } from '@/lib/rank-brackets';
import { okResponse } from '@/lib/route-helpers';
import { getPairingReader } from '@/lib/stats';

/**
 * The match plan's matchups (Bubble 2.5, 2026-12-23).
 *
 * GET ?me=<id>&foes=1,2,3&rank=<bracket slug, optional> → { foes: [{ id, edge }] }:
 * how the player's brawler does against each enemy, in win rate over its own
 * usual one (0.03 is three points better), best first. An enemy without
 * enough battles against it is left out. The same for everyone, so it is
 * cached by URL.
 */
export const dynamic = 'force-dynamic';

const valid = (n: number) => Number.isInteger(n) && n >= 16_000_000 && n <= 16_999_999;

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const me = Number(q.get('me'));
  const foes = [...new Set((q.get('foes') ?? '').split(',').map(Number))];
  if (!valid(me) || foes.length === 0 || foes.length > 3 || !foes.every(valid)) {
    return Response.json({ error: 'bad request' }, { status: 400 });
  }
  const against = await getPairingReader('enemy', 21, bracketBySlug(q.get('rank'))?.id).catch(() => null);
  if (!against) return Response.json({ error: 'data' }, { status: 503 });
  const rows = foes.flatMap((id) => {
    const edge = against([id]).get(me)?.edge;
    return edge === undefined || edge === null ? [] : [{ id, edge }];
  });
  return okResponse({ foes: rows.sort((a, b) => b.edge - a.edge) }, 600);
}
