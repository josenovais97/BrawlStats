import { tagForSlug } from '@/lib/bubble-supporter';
import { isSlug } from '@/lib/profile-slug';
import { SITE_URL } from '@/lib/site';

/**
 * A Bubble Supporter's short profile link (2026-12-02): brawlzone.net/u/woody
 * goes to their profile. One indexed lookup; not a page. The redirect is
 * temporary (307) and cached briefly, because a link is freed when its badge
 * comes down and may later belong to someone else.
 */

export const dynamic = 'force-dynamic';

export async function GET(_request: Request, { params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const lower = slug.toLowerCase();
  const tag = isSlug(lower) ? await tagForSlug(lower).catch(() => null) : null;
  if (!tag) return new Response('Not found', { status: 404, headers: { 'cache-control': 'public, max-age=300' } });
  return new Response(null, {
    status: 307,
    headers: { location: `${SITE_URL}/player/${tag}`, 'cache-control': 'public, max-age=300' },
  });
}
