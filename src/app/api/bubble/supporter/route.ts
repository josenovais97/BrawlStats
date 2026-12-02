import type { NextRequest } from 'next/server';

import { isSupporterToken, setSupporter } from '@/lib/bubble-supporter';
import { isSupporterStatus } from '@/lib/supporter-status';
import { normalizeTag } from '@/lib/tags';

/**
 * Bubble Supporter badge (app 1.47), see lib/bubble-supporter.
 *
 * POST {tag, token, on}: a supporter's app puts its badge up (on: true) or
 * takes it down (on: false, needs the token that put it up).
 *
 * status (2026-12-02): with on: true, the profile's status line, a key of
 * lib/supporter-status or null for none. Left as it was when absent, so an
 * app before the status picker never clears one.
 */

export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as {
    tag?: unknown;
    token?: unknown;
    on?: unknown;
    status?: unknown;
  } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  const token = body?.token;
  if (!tag || !isSupporterToken(token) || typeof body?.on !== 'boolean') {
    return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  }
  const status = body.status === undefined ? undefined : isSupporterStatus(body.status) ? body.status : null;
  const result = await setSupporter(tag, token, body.on, status);
  if (result === 'bad') return Response.json({ error: 'refused' }, { status: 400, headers: NO_STORE });
  if (result === 'denied') return Response.json({ error: 'not yours' }, { status: 403, headers: NO_STORE });
  return Response.json({ ok: true, on: body.on }, { headers: NO_STORE });
}
