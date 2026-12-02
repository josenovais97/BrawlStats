import type { NextRequest } from 'next/server';

import { challengesFor, createChallenge, declineChallenge, isChallengeTarget } from '@/lib/bubble-challenge';
import { normalizeTag } from '@/lib/tags';

/**
 * Friend challenges (2026-12-02, lib/bubble-challenge).
 *
 * GET ?tag=TAG  that player's challenges, sent and received, last three days.
 * POST {from, to, target}  a new one (target 3, 5 or 10 wins, 24 hours).
 * POST {id, tag, decline: true}  the challenged player turns it down.
 */

export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function GET(request: NextRequest) {
  const tag = normalizeTag(request.nextUrl.searchParams.get('tag'));
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400, headers: NO_STORE });
  return Response.json({ challenges: await challengesFor(tag).catch(() => []) }, { headers: NO_STORE });
}

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  if (body?.decline === true) {
    const tag = normalizeTag(typeof body.tag === 'string' ? body.tag : null);
    if (!tag || typeof body.id !== 'string') return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
    const ok = await declineChallenge(body.id, tag).catch(() => false);
    return Response.json({ ok }, { status: ok ? 200 : 404, headers: NO_STORE });
  }
  const from = normalizeTag(typeof body?.from === 'string' ? body.from : null);
  const to = normalizeTag(typeof body?.to === 'string' ? body.to : null);
  if (!from || !to || !isChallengeTarget(body?.target)) return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  const made = await createChallenge(from, to, body.target).catch(() => ({ result: 'bad' as const }));
  if (made.result === 'busy') return Response.json({ error: 'too many' }, { status: 429, headers: NO_STORE });
  if (made.result === 'bad' || !('challenge' in made)) return Response.json({ error: 'refused' }, { status: 400, headers: NO_STORE });
  return Response.json({ challenge: made.challenge, open: made.result === 'open' }, { headers: NO_STORE });
}
