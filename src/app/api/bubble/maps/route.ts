import type { NextRequest } from 'next/server';

import { mapGuide } from '@/lib/bubble-maps';
import { bracketBySlug, RANK_BRACKETS } from '@/lib/rank-brackets';
import { okResponse } from '@/lib/route-helpers';

/**
 * GET /api/bubble/maps?rank=diamond|mythic|legendary|masters&lang= — the
 * app's map guide, and the map names its draft reader looks for (Bubble 2.5,
 * lib/bubble-maps). The same bytes for every player, so the edge answers
 * nearly all of them, and the phone keeps its copy for a day.
 */
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const guide = await mapGuide(bracketBySlug(q.get('rank')) ?? RANK_BRACKETS[1], q.get('lang')).catch(() => null);
  return guide ? okResponse(guide, 21_600) : Response.json({ error: 'no data' }, { status: 503 });
}
