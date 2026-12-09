import { GIVEAWAY, PAST_GIVEAWAYS, PRIZE_ART, PRIZE_COUNT, hasClosed, isOpen, nextDraw } from '@/lib/giveaway';
import { getGiveawayDraws } from '@/lib/giveaway-result';
import { okResponse } from '@/lib/route-helpers';
import { SITE_URL } from '@/lib/site';

/**
 * The giveaway for the Bubble app's Home card (1.49, 2026-12-09, owner:
 * "include giveaways if no giveaways at the moment, just show last giveaway
 * and previous winners").
 *
 * While one runs: the prize, its art, how many, the next draw and the winners
 * so far. When none runs: `live: false` with the last one's winners, then
 * the earlier ones. Names only, never tags. The page itself is
 * /giveaway/app, which the card opens.
 */
export const revalidate = 300;

export async function GET() {
  const draws = await getGiveawayDraws().catch(() => []);
  const live = isOpen() && !hasClosed();
  const latest = [...draws].reverse().find((d) => d.winners.length > 0) ?? null;
  return okResponse(
    {
      live,
      id: GIVEAWAY.id,
      prize: GIVEAWAY.prize,
      count: PRIZE_COUNT,
      art: `${SITE_URL}${PRIZE_ART}`,
      next: live ? nextDraw() : null,
      closes: GIVEAWAY.closesAt,
      // The newest draw's winners, then every giveaway before this one.
      winners: latest ? latest.winners.map((w) => w.name).filter(Boolean) : [],
      drawnAt: latest?.drawAt ?? null,
      past: PAST_GIVEAWAYS.map((g) => ({ id: g.id, prize: g.prize, endedAt: g.endedAt, winners: g.winners })),
    },
    300,
  );
}
