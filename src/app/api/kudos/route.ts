import type { NextRequest } from 'next/server';

import { isSupporter } from '@/lib/bubble-supporter';
import { isKudosKind, kudosTotals, recordKudos } from '@/lib/profile-kudos';
import { normalizeTag } from '@/lib/tags';

/**
 * Kudos on a Bubble Supporter's profile (2026-12-02): POST { tag, kind } ->
 * { counted, totals }. One per visitor, profile and day; see lib/profile-kudos.
 * Only supporters' profiles take them.
 */

export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as { tag?: unknown; kind?: unknown } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  if (!tag || !isKudosKind(body?.kind)) return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  if (!(await isSupporter(tag).catch(() => false))) return Response.json({ error: 'not a supporter' }, { status: 404, headers: NO_STORE });
  const viewer =
    request.headers.get('cf-connecting-ip') ?? request.headers.get('x-forwarded-for')?.split(',')[0]?.trim() ?? 'unknown';
  const counted = recordKudos(tag, body.kind, viewer, request.headers.get('user-agent'));
  const totals = await kudosTotals(tag).catch(() => null);
  return Response.json({ counted, totals }, { headers: NO_STORE });
}
