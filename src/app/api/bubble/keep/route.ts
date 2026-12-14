import type { NextRequest } from 'next/server';

import { registerKept, readKept } from '@/lib/kept-games';
import { normalizeTag } from '@/lib/tags';

/**
 * Every game kept (app 1.53, 2026-12-14), see lib/kept-games.
 *
 * POST {tag, token, name?}: a Supporter's app asks for its player's games to
 * be kept, badge or no badge, about once a day. Answers how many are kept so
 * far and since when, so the app can say so.
 */
export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as { tag?: unknown; token?: unknown; name?: unknown } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  if (!tag) return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  const result = await registerKept(tag, body?.token, typeof body?.name === 'string' ? body.name : null).catch(() => 'bad' as const);
  if (result === 'bad') return Response.json({ error: 'refused' }, { status: 400, headers: NO_STORE });
  if (result === 'denied') return Response.json({ error: 'not yours' }, { status: 403, headers: NO_STORE });
  const page = await readKept(tag, null, 1).catch(() => null);
  return Response.json({ ok: true, count: page?.count ?? 0, since: page?.since ?? null }, { headers: NO_STORE });
}
