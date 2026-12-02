import { supporterWall } from '@/lib/bubble-supporter';
import { SITE_URL } from '@/lib/site';

/**
 * The Supporter wall (app 1.47, 2026-12-02): GET -> { count, supporters:
 * [{ tag, name, icon, since }] }, newest first. Only supporters whose app
 * shows the badge; see lib/bubble-supporter. Rebuilt every ten minutes at
 * most, so this costs a map lookup per request.
 */

export const dynamic = 'force-dynamic';

export async function GET() {
  const wall = await supporterWall().catch(() => ({ count: 0, entries: [] }));
  const supporters = wall.entries.map((e) => ({
    ...e,
    icon: e.icon.startsWith('http') ? e.icon : `${SITE_URL}${e.icon.startsWith('/') ? '' : '/'}${e.icon}`,
  }));
  return Response.json(
    { count: wall.count, supporters },
    { headers: { 'cache-control': 'public, max-age=300' } },
  );
}
