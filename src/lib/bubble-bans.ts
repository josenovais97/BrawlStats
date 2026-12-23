import 'server-only';

import { MIN_BAN_BATTLES, MIN_MAP_BAN_BATTLES, type BanList, type RankKey } from '@/lib/ranked-numbers';
import { getRankNumbers } from '@/lib/ranked-numbers-data';

const ABOVE: readonly RankKey[] = ['mythic', 'legendary', 'masters'];

export interface BansAt {
  battles: number;
  /** The rank had too few games, and a wider set answers. */
  wide: boolean;
  /** [brawler, share of games it is banned in], most banned first. */
  all: BanList;
  maps: Record<string, { wide: boolean; bans: BanList }>;
}

/**
 * This week's bans at a rank, over everything and map by map. A map with too
 * few games at the rank answers with Mythic and up, then with every rank, and
 * says so. For the panel's Draft tab and the app's map guide.
 */
export async function bansAt(key: RankKey): Promise<BansAt> {
  const chain: RankKey[] = key === 'all' ? ['all'] : ABOVE.includes(key) ? [key, 'mythic-plus', 'all'] : [key, 'all'];
  const sets = await Promise.all(chain.map((k) => getRankNumbers(k).catch(() => null)));
  const overall = sets.find((s) => s && s.battles >= MIN_BAN_BATTLES) ?? null;
  const maps: BansAt['maps'] = {};
  sets.forEach((set, i) => {
    for (const m of set?.maps ?? []) {
      if (maps[m.map] || m.battles < MIN_MAP_BAN_BATTLES) continue;
      maps[m.map] = { wide: i > 0, bans: m.bans };
    }
  });
  return { battles: overall?.battles ?? 0, wide: overall !== null && overall !== sets[0], all: (overall?.bans ?? []).filter(([, r]) => r >= 0.005), maps };
}
