import type { NextRequest } from 'next/server';

import { battleMeta } from '@/lib/bubble-battle-meta';
import { readKept, tokenMatches } from '@/lib/kept-games';
import { normalizeTag } from '@/lib/tags';

/**
 * A Bubble Supporter's archive (app 1.53, 2026-12-14), see lib/kept-games.
 *
 * POST {tag, token, before?, lang?}: the kept games, newest first, a page at
 * a time (`before` is the oldest `t` the app already has), with the names and
 * pictures beside them as /api/bubble/battles gives them. Only for the
 * purchase the tag was kept for. A POST, so the token never sits in a URL or
 * an access log.
 */
export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };
const T = /^\d{8}T\d{6}(\.\d+)?Z$/;

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as { tag?: unknown; token?: unknown; before?: unknown; lang?: unknown } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  if (!tag) return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  if (!(await tokenMatches(tag, body?.token).catch(() => false))) {
    return Response.json({ error: 'not yours' }, { status: 403, headers: NO_STORE });
  }
  const before = typeof body?.before === 'string' && T.test(body.before) ? body.before : null;
  const page = await readKept(tag, before);
  const meta = await battleMeta(page.games, typeof body?.lang === 'string' ? body.lang : null);
  return Response.json({ ...page, ...meta }, { headers: NO_STORE });
}
