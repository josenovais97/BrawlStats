import type { NextRequest } from 'next/server';

import { ensureSlug, isRingId, isSupporterToken, setSupporter, shortLink } from '@/lib/bubble-supporter';
import { isSupporterStatus } from '@/lib/supporter-status';
import { isSupporterTheme } from '@/lib/supporter-theme';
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
 *
 * cover (2026-12-02): the same for the brawler on the profile cover, an id
 * or null for the trophy main. The answer to a badge going up carries the
 * short profile link, { link }, made on the spot if need be. theme likewise:
 * the profile's colour (lib/supporter-theme), null for gold; and ring (app
 * 1.51): the ring on their bubble, which friends see round their picture.
 */

export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as {
    tag?: unknown;
    token?: unknown;
    on?: unknown;
    status?: unknown;
    cover?: unknown;
    theme?: unknown;
    ring?: unknown;
  } | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  const token = body?.token;
  if (!tag || !isSupporterToken(token) || typeof body?.on !== 'boolean') {
    return Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });
  }
  const status = body.status === undefined ? undefined : isSupporterStatus(body.status) ? body.status : null;
  const cover =
    body.cover === undefined
      ? undefined
      : Number.isInteger(body.cover) && (body.cover as number) >= 16_000_000 && (body.cover as number) < 17_000_000
        ? (body.cover as number)
        : null;
  const theme = body.theme === undefined ? undefined : isSupporterTheme(body.theme) ? body.theme : null;
  const ring = body.ring === undefined ? undefined : isRingId(body.ring) ? body.ring : null;
  const result = await setSupporter(tag, token, body.on, status, cover, theme, ring);
  if (result === 'bad') return Response.json({ error: 'refused' }, { status: 400, headers: NO_STORE });
  if (result === 'denied') return Response.json({ error: 'not yours' }, { status: 403, headers: NO_STORE });
  const slug = body.on ? await ensureSlug(tag).catch(() => null) : null;
  return Response.json({ ok: true, on: body.on, link: slug ? shortLink(slug) : null }, { headers: NO_STORE });
}
