import type { NextRequest } from 'next/server';

import { prizesFor } from '@/lib/kept-games';
import { normalizeTag } from '@/lib/tags';

/**
 * Giveaway skins a Bubble Supporter won while in the draw automatically
 * (app 1.53, 2026-12-14). They left no email, so the app is how the link
 * reaches them: POST {tag, token} -> {prizes: [{giveaway, draw, prize, url,
 * until}]}, only for the purchase that entered them, until the claim window
 * ends. Written by deploy/bin/brawlzone-giveaway-draw.
 */
export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as { tag?: unknown; token?: unknown } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  if (!tag) return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  const prizes = await prizesFor(tag, body?.token).catch(() => []);
  return Response.json({ prizes }, { headers: NO_STORE });
}
