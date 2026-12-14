import type { NextRequest } from 'next/server';

import { keepAll } from '@/lib/kept-games';

/**
 * POST /api/cron/keep-games: reads every kept Supporter's battle log into
 * their archive (lib/kept-games). Called every twenty minutes by
 * deploy/bin/brawlzone-keep-games; fails closed without CRON_SECRET.
 */
export const dynamic = 'force-dynamic';

export async function POST(request: NextRequest) {
  const secret = process.env.CRON_SECRET;
  if (!secret || request.headers.get('authorization') !== `Bearer ${secret}`) {
    return Response.json({ error: 'unauthorized' }, { status: 401 });
  }
  const result = await keepAll();
  return Response.json(result, { headers: { 'cache-control': 'no-store' } });
}
