import type { NextRequest } from 'next/server';

import { getBattleLog } from '@/lib/bs-api';
import { battleMeta } from '@/lib/bubble-battle-meta';
import { type BattleGame, battleFromLog, mergeBattles } from '@/lib/bubble-battles';
import { keptAmong, saveKept } from '@/lib/kept-games';
import { isOptedOut } from '@/lib/opted-out';
import { okResponse } from '@/lib/route-helpers';
import { getStoredBattles } from '@/lib/stats';
import { normalizeTag } from '@/lib/tags';

/**
 * Battle History for the Bubble app (2026-12-10).
 *
 * GET ?tags=<tag,tag,...>&lang= (the player and their friends) -> for each, the
 * last games with everything known about them: both teams, who banned what,
 * kills, deaths, damage, healing and the Star Player. The live battle log
 * first (25 battles, Ranked and trophies), then the Ranked games the sampler
 * kept before those, about two weeks back. Names, faces, mode and map art come
 * once, beside the games, in the app's language.
 *
 * The phone keeps what it has been given, so its history grows past what
 * either source holds. A Bubble Supporter's live games also go into their
 * archive on the server (lib/kept-games, 2026-12-14), between the timer's reads. Opted-out players are never
 * answered for, and appear in other people's games as a brawler with no name.
 */
export const dynamic = 'force-dynamic';

const MAX_TAGS = 6;
const MAX_GAMES = 120;

export async function GET(request: NextRequest) {
  const q = request.nextUrl.searchParams;
  const tags = [
    ...new Set(
      (q.get('tags') ?? '')
        .split(',')
        .map((t) => normalizeTag(t))
        .filter((t): t is string => Boolean(t) && !isOptedOut(t)),
    ),
  ].slice(0, MAX_TAGS);
  if (tags.length === 0) return Response.json({ error: 'no tags' }, { status: 400 });

  const [kept, games] = await Promise.all([
    keptAmong(tags).catch(() => new Set<string>()),
    Promise.all(
      tags.map(async (tag) => {
        const [live, stored] = await Promise.all([
          getBattleLog(tag)
            .then((r) => r.items.map((e) => battleFromLog(e, tag, isOptedOut)).filter((g): g is BattleGame => g !== null))
            .catch(() => null),
          getStoredBattles(tag, MAX_GAMES),
        ]);
        return [tag, live, live === null && stored.length === 0 ? null : mergeBattles(live ?? [], stored, MAX_GAMES)] as const;
      }),
    ),
  ]);

  for (const [tag, live] of games) if (live && kept.has(tag)) void saveKept(tag, live).catch(() => 0);
  const all = games.flatMap(([, , list]) => list ?? []);
  const meta = await battleMeta(all, q.get('lang'));

  return okResponse(
    {
      // null: the log could not be read and nothing is stored, so keep what the phone has.
      players: Object.fromEntries(games.map(([tag, , list]) => [tag, list])),
      ...meta,
    },
    60,
  );
}
