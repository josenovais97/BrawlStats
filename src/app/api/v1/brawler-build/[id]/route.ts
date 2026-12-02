import type { NextRequest } from 'next/server';

import { gadgetIconUrl, gearIconUrl, getBrawlerMap, starPowerIconUrl } from '@/lib/brawlapi';
import { getOfficialBrawlers } from '@/lib/bs-api';
import { BrawlApiError } from '@/lib/errors';
import { errorResponse, okResponse } from '@/lib/route-helpers';
import { getBrawlerAbilityChoices, getBrawlerBuild, type AbilityChoice } from '@/lib/stats';

/**
 * GET /api/v1/brawler-build/123
 *
 * What sampled owners of one brawler have unlocked, for the overlay panel.
 *
 * Fetched on tap rather than rendered into the panel, because the panel
 * already carries seven modes of tier data and most brawlers in it are never
 * tapped. Loading ~90 builds to serve the two someone actually looks at would
 * be the larger share of the payload, on a window opened over mobile data.
 *
 * Under `/api/`, which `robots.txt` already disallows — see `lib/crawl-policy`.
 */
export const revalidate = 3600;

/*
 * How long the build waits for the "buy first" numbers. Uncached, that query
 * took about two minutes a brawler while the sampler ran (measured
 * 2026-12-02, right after a deploy), and the bubble's build sheet must never
 * hang on it: past this the build answers without the block, the query goes
 * on filling the cache (brawler pages share it), and a later open has it.
 */
const FIRST_BUY_WAIT_MS = 1500;

function within<T>(promise: Promise<T>, ms: number): Promise<T | null> {
  return Promise.race([promise, new Promise<null>((resolve) => setTimeout(() => resolve(null), ms))]);
}

export async function GET(
  _request: NextRequest,
  { params }: { params: Promise<{ id: string }> },
) {
  try {
    const brawlerId = Number((await params).id);
    if (!Number.isInteger(brawlerId) || brawlerId <= 0) {
      return errorResponse(new BrawlApiError('notFound', 'Not a brawler id'));
    }

    const [build, brawlerMeta, official, choices] = await Promise.all([
      getBrawlerBuild(brawlerId),
      getBrawlerMap().catch(() => new Map()),
      getOfficialBrawlers()
        .then((r) => r.items.find((b) => b.id === brawlerId))
        .catch(() => undefined),
      // Which one people buy first (2026-12-02, the Builds tab): a failure
      // here costs the card that block, never the build itself.
      within(getBrawlerAbilityChoices(brawlerId).catch(() => null), FIRST_BUY_WAIT_MS),
    ]);

    if (!build || build.sampleSize === 0) {
      return okResponse({ brawlerId, owners: 0, gears: [], starPower: null, gadget: null, firstBuy: null });
    }

    // The artwork mirror names star powers and gadgets; the official catalogue
    // is the only place gear names appear.
    const meta = brawlerMeta.get(brawlerId);
    // The mirror's icons, which the app was built against, rather than the
    // site's Fan Kit ones (`getBrawlerMap` carries those): what the app shows
    // is its owner's call, made in an app release.
    const accessories = new Map<number, { name: string; imageUrl: string }>();
    for (const a of meta?.starPowers ?? []) accessories.set(a.id, { name: a.name, imageUrl: starPowerIconUrl(a.id) });
    for (const a of meta?.gadgets ?? []) accessories.set(a.id, { name: a.name, imageUrl: gadgetIconUrl(a.id) });
    const gearNames = new Map((official?.gears ?? []).map((g) => [g.id, g.name]));

    /*
     * The most-owned option of a kind, always returned when there is one.
     *
     * These were gated behind a divergence threshold, on the reasoning that
     * owners hold both star powers and both gadgets so the larger half is a
     * coin flip. That is still true, and measured across the sampled pool no
     * brawler's split ever cleared it — which meant the card showed gears and
     * nothing else. The share travels with the item precisely so a 51/49 reads
     * as the tie it is, rather than being hidden on the reader's behalf.
     */
    const ability = (options: typeof build.starPowers) => {
      const top = options[0];
      if (!top) return null;
      const named = accessories.get(top.itemId);
      return {
        itemId: top.itemId,
        name: named?.name ?? `#${top.itemId}`,
        imageUrl: named?.imageUrl ?? null,
        share: top.share,
      };
    };

    /*
     * "Buy first" (2026-12-02): among players who own exactly one of the two
     * gadgets (or star powers), the one most of them chose. The same reading
     * as the brawler page's "Most owners buy ... first" line, and published on
     * the same terms: only with two options to choose between, so a brawler
     * with one known gadget never gets advice that is no choice at all.
     */
    const firstPick = (rows: AbilityChoice[] | undefined) => {
      const top = rows && rows.length > 1 ? rows[0] : undefined;
      const named = top ? accessories.get(top.itemId) : undefined;
      if (!top || !named) return null;
      return {
        itemId: top.itemId,
        name: named.name,
        imageUrl: named.imageUrl,
        share: top.share,
        winRate: top.winRate,
      };
    };
    const firstBuy = choices
      ? {
          gadget: firstPick(choices.gadgets),
          starPower: firstPick(choices.starPowers),
          players: choices.sampleSize,
          confidence: choices.confidence,
        }
      : null;
    // Without the numbers (not cached yet), ask again sooner.
    const maxAge = choices ? 60 : 10;

    return okResponse({
      brawlerId,
      owners: build.sampleSize,
      // Two, because that is how many a player equips.
      gears: build.gears.slice(0, 2).map((g) => ({
        itemId: g.itemId,
        name: gearNames.get(g.itemId) ?? `#${g.itemId}`,
        imageUrl: gearIconUrl(g.itemId),
        share: g.share,
      })),
      starPower: ability(build.starPowers),
      gadget: ability(build.gadgets),
      firstBuy: firstBuy && (firstBuy.gadget || firstBuy.starPower) ? firstBuy : null,
    }, maxAge);
  } catch (error) {
    return errorResponse(error);
  }
}
