import { GIVEAWAY_PUBLIC } from '@/lib/giveaway';
import { claimDaily } from '@/lib/giveaway-data';

/** POST /api/giveaway/daily {code}: a finished daily challenge puzzle, one point a day. */
export const dynamic = 'force-dynamic';

export async function POST(request: Request) {
  if (!GIVEAWAY_PUBLIC) return Response.json({ result: 'no' }, { status: 404 });
  const body = (await request.json().catch(() => ({}))) as { code?: unknown };
  const result = await claimDaily(String(body.code ?? ''));
  return Response.json({ result }, { status: result === 'no' ? 400 : 200, headers: { 'cache-control': 'no-store' } });
}
