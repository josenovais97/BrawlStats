import { bansAt } from '@/lib/bubble-bans';
import { isRankKey, type RankKey } from '@/lib/ranked-numbers';

/**
 * Who gets banned, for the Bubble panel (2026-11-25): this week's share of
 * Ranked games each brawler is banned in, over everything and map by map (see
 * lib/bubble-bans). Five addresses: every rank and the four brackets.
 */
export const revalidate = 7200;

/* Runtime ISR -- see AGENTS.md trap 1. */
export async function generateStaticParams() {
  return [];
}

export async function GET(_request: Request, { params }: { params: Promise<{ rank: string }> }) {
  const { rank } = await params;
  if (rank !== 'all' && (!isRankKey(rank) || rank === 'mythic-plus')) return Response.json(null, { status: 404 });
  return Response.json(await bansAt(rank as RankKey), {
    headers: { 'cache-control': 'public, max-age=600, s-maxage=3600, stale-while-revalidate=86400' },
  });
}
