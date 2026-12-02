import type { NextRequest } from 'next/server';

import { dailyResults, isDailyMode, isRecentDay, recordDaily } from '@/lib/bubble-daily';
import { normalizeTag } from '@/lib/tags';

/**
 * Daily challenge results from the Bubble app (2026-12-02, lib/bubble-daily).
 *
 * GET ?tags=A,B&day=YYYY-MM-DD  those players' results that day (30 tags at most).
 * POST {tag, day, mode, solved, guesses}  one finished puzzle (today or yesterday, UTC).
 */

export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function GET(request: NextRequest) {
  const params = request.nextUrl.searchParams;
  const day = params.get('day');
  if (!isRecentDay(day)) return Response.json({ error: 'bad day' }, { status: 400, headers: NO_STORE });
  const tags = [...new Set((params.get('tags') ?? '').split(',').map((t) => normalizeTag(t)).filter((t): t is string => !!t))].slice(0, 30);
  return Response.json({ day, results: await dailyResults(tags, day).catch(() => ({})) }, { headers: NO_STORE });
}

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  const guesses = body?.guesses;
  if (
    !tag ||
    !isRecentDay(body?.day) ||
    !isDailyMode(body?.mode) ||
    typeof body?.solved !== 'boolean' ||
    typeof guesses !== 'number' ||
    !Number.isInteger(guesses) ||
    guesses < 1 ||
    guesses > 60
  ) {
    return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  }
  const ok = await recordDaily(tag, body.day, body.mode, body.solved, guesses).catch(() => false);
  return Response.json({ ok }, { headers: NO_STORE });
}
