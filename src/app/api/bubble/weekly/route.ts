import type { NextRequest } from 'next/server';

import { outdraftView } from '@/lib/outdraft-view';
import { okResponse } from '@/lib/route-helpers';
import { addDays, isOpenWeek, weekOf } from '@/lib/weekly-draft';
import { weeklyBoard } from '@/lib/weekly-draft-data';

/**
 * GET /api/bubble/weekly?week=YYYY-MM-DD&lang= — Weekly Outdraft's five maps
 * (Bubble 2.2, lib/weekly-draft), in the shape of /api/bubble/outdraft with
 * the week and the day the next one starts. The phone names the week it thinks
 * it is, so the edge keeps each week's answer apart; the answer says which one
 * it really is.
 */
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const asked = q.get('week');
  const week = isOpenWeek(asked) ? asked : weekOf();
  const board = await weeklyBoard(week).catch(() => null);
  if (!board) return Response.json({ error: 'no data' }, { status: 503 });
  return okResponse({ ...(await outdraftView(board, q.get('lang'))), week, next: addDays(week, 7) }, asked === week ? 21_600 : 300);
}
