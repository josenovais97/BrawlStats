import type { NextRequest } from 'next/server';

import { normalizeTag } from '@/lib/tags';
import { isOpenWeek, WEEKLY_MAPS } from '@/lib/weekly-draft';
import { recordDraft, weeklyResults } from '@/lib/weekly-draft-data';

/**
 * Weekly Outdraft's points (Bubble 2.2, lib/weekly-draft-data).
 *
 * GET ?week=&tag=&tags=A,B  the player's and their friends' points that week
 *   (30 friends at most) and, after all five maps, the player's place.
 * POST {tag, week, map, bans, picks}  one finished draft. The site plays it
 *   again and answers with the points it counts; the first one on a map stays.
 */
export const dynamic = 'force-dynamic';

const NO_STORE = { 'cache-control': 'no-store' };
const bad = () => Response.json({ error: 'bad request' }, { status: 400, headers: NO_STORE });

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const week = q.get('week');
  if (!isOpenWeek(week)) return bad();
  const friends = [...new Set((q.get('tags') ?? '').split(',').map((t) => normalizeTag(t)).filter((t): t is string => !!t))].slice(0, 30);
  const read = await weeklyResults(normalizeTag(q.get('tag')), friends, week).catch(() => null);
  return Response.json(read ? { week, ...read } : { error: 'data' }, { status: read ? 200 : 503, headers: NO_STORE });
}

export async function POST(request: NextRequest) {
  const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
  const tag = normalizeTag(typeof body?.tag === 'string' ? body.tag : null);
  const ids = (v: unknown): v is number[] => Array.isArray(v) && v.length === 3 && v.every((n) => Number.isInteger(n));
  const map = body?.map;
  if (!tag || !isOpenWeek(body?.week) || typeof map !== 'number' || !Number.isInteger(map) || map < 0 || map >= WEEKLY_MAPS || !ids(body.bans) || !ids(body.picks)) return bad();
  const points = await recordDraft(tag, body.week, map, body.bans, body.picks).catch(() => undefined);
  // Down is worth another try later; a draft that could not have happened is not.
  if (points === undefined) return Response.json({ error: 'data' }, { status: 503, headers: NO_STORE });
  return points === null ? bad() : Response.json({ points }, { headers: NO_STORE });
}
