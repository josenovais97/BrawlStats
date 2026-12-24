import { cdnPlayerIconUrl } from '@/lib/brawlapi';
import { getPlayer } from '@/lib/bs-api';
import { getSeasonState } from '@/lib/ranked-seasons';
import { normalizeTag } from '@/lib/tags';
import { recordLookup } from '@/lib/stats';
import { lastBubble, rememberBubble } from '@/lib/bubble-last';
import { toApiError } from '@/lib/errors';

/**
 * What one account can actually field, for the overlay.
 *
 * The bubble shows the global meta: it names the best pick on a map whether or
 * not you own it. This is the missing half — the ids, power levels and
 * hypercharge ownership that let the panel say "and here is your best pick",
 * and dim the ones you cannot take.
 *
 * Deliberately thin. The full player payload carries battle logs, club, skins
 * and a dozen counters, and the overlay needs three fields per brawler. Sending
 * the rest would be tens of kilobytes over mobile data, mid-match, for nothing.
 *
 * **Called once a day, not once a draft.** The panel caches the answer in its
 * own storage and refreshes in the background, because a roster changes when
 * you level a brawler and not between two games. That matters: a player fetch
 * is an uncached upstream call, which is exactly the shape of read AGENTS.md
 * warns about — one per panel open would put a live API call on the hot path
 * of a feature that exists to be opened constantly.
 */

export const dynamic = 'force-dynamic';

export async function GET(request: Request) {
  const raw = new URL(request.url).searchParams.get('tag');
  const tag = normalizeTag(raw);
  if (!tag) return Response.json({ error: 'no tag' }, { status: 400 });

  let player;
  try {
    player = await getPlayer(tag);
  } catch (err) {
    /*
     * Only a tag that does not exist is "not found" (2026-11-11). The app read
     * every failure that way, so a Supercell maintenance reopened the tag
     * field with "No account with that tag" and the "Add your player tag"
     * card. Any other failure serves the last good answer for this tag.
     */
    const code = toApiError(err).code;
    if (code !== 'notFound' && code !== 'invalidTag') {
      const last = await lastBubble<Record<string, unknown>>('roster', tag);
      if (last) return Response.json({ ...last, stale: true }, { headers: { 'cache-control': 'no-store' } });
    }
    return Response.json({ error: 'lookup failed' }, { status: 404 });
  }

  /*
   * The same enrolment the profile page performs. A tag typed into the overlay
   * is a real account someone cares about, and widening the sampling pool is
   * the whole reason the tier list has numbers — so it would be strange to
   * take the lookup and not the sample.
   *
   * Safe to call on every request: it upserts one row per tag per day.
   */
  recordLookup({
    tag: normalizeTag(player.tag),
    name: player.name,
    trophies: player.trophies,
    highestTrophies: player.highestTrophies,
    brawlerCount: player.brawlers.length,
    iconId: player.icon?.id,
    rankedElo: player.rankedElo,
    rankedRankName: player.rankedRankName,
    highestRankedElo: player.highestAllTimeRankedElo,
    highestRankedRankName: player.highestAllTimeRankedRankName,
    roster: player.brawlers.map((b) => ({ id: b.id, power: b.power })),
  }).catch(() => {
    /* Never let the sampling side-effect fail the reply. */
  });

  // The season's free brawlers: anyone can field them in Ranked, maxed (2.5).
  const season = await getSeasonState().catch(() => null);

  const body = {
      free: season?.current?.brawlers.map((b) => b.id) ?? [],
      tag: normalizeTag(player.tag),
      name: player.name,
      /*
       * For the app's account card. It confirms the tag belongs to the person
       * typing it — a name and a face are checkable at a glance where a string
       * of characters is not, and a tag with one wrong character is otherwise
       * a silent mistake that just makes every filter look broken.
       */
      iconUrl: cdnPlayerIconUrl(player.icon?.id),
      trophies: player.trophies,
      // Current Ranked rank, so the panel can open on the player's bracket.
      rankName: player.rankedRankName ?? null,
      // For the panel's rank progress ("80 to Mythic III"), 2026-11-06.
      elo: player.rankedElo ?? null,
      brawlers: player.brawlers.map((b) => ({
        id: b.id,
        power: b.power,
        // The brawlers the player is good with (2.6): the draft bar names one
        // when it is also good on the map.
        trophies: b.trophies,
        // `hyperCharges` is absent for a brawler with none, and an empty array
        // for one that has the ability but has not unlocked it. Both mean the
        // same thing to the filter: you cannot field a hypercharge.
        hypercharge: (b.hyperCharges?.length ?? 0) > 0,
        // What is unlocked on it (2026-12-17): the panel's brawler sheet ticks
        // off the build it shows against these.
        gadgets: b.gadgets.map((g) => g.id),
        starPowers: b.starPowers.map((s) => s.id),
        gears: b.gears.map((g) => g.id),
        buffies: { gadget: Boolean(b.buffies?.gadget), starPower: Boolean(b.buffies?.starPower), hyperCharge: Boolean(b.buffies?.hyperCharge) },
      })),
  };
  rememberBubble('roster', body.tag, body).catch(() => {
    /* A lost copy only matters during the next outage. */
  });
  return Response.json(body, { headers: { 'cache-control': 'no-store' } });
}
