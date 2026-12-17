import { okResponse } from '@/lib/route-helpers';
import { getUpgradeWorth } from '@/lib/stats';
import type { WorthKind } from '@/lib/upgrade-worth';

export const dynamic = 'force-dynamic';

/**
 * GET /api/bubble/worth -- "Worth buying?" for the Bubble's Builds tab and
 * brawler sheet (2026-12-17).
 *
 *   { items: [{ brawlerId, kind, withRate, withoutRate, delta, players: { with, without } }] }
 *
 * `kind`: hyperCharge, buffieGadget, buffieStarPower or buffieHyperCharge.
 * Biggest gap first. Empty until the precompute job has run (lib/upgrade-worth
 * says how it is measured). The same for everyone, so cached at the edge.
 */
export async function GET() {
  const all = await getUpgradeWorth().catch(() => null);
  const items = Object.entries(all ?? {})
    .flatMap(([id, kinds]) =>
      Object.entries(kinds).map(([kind, w]) => ({ brawlerId: Number(id), kind: kind as WorthKind, ...w! })),
    )
    .sort((a, b) => b.delta - a.delta);
  return okResponse({ items }, 3600);
}
