'use client';

import { useEffect, useState } from 'react';

/**
 * The player's own Ranked numbers, as the Bubble app writes them into the
 * panel's storage before the page loads (2026-12-02, the app's
 * Account.bootstrapScript): their record on each map, with each brawler, and
 * the enemy brawler that beats them most, from the games the phone keeps
 * (30 days). Nothing here is fetched or sent; older apps write nothing and
 * the panel shows nothing extra.
 */

export interface MyMap {
  w: number;
  l: number;
  /** Brawler id -> [wins, losses] on this map. */
  b: Record<string, [number, number]>;
}

export interface MyStats {
  /** Keyed by the map's English name, as the panel's maps are. */
  maps: Record<string, MyMap>;
  /** "Your ban": the enemy brawler that beat the player most, if one stands out. */
  ban: { id: number; lost: number; of: number } | null;
}

const KEY = 'brawlzone-bubble-mine';

export function readMyStats(): MyStats | null {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) ?? 'null') as Partial<MyStats> | null;
    if (!raw || typeof raw !== 'object' || typeof raw.maps !== 'object' || raw.maps === null) return null;
    const ban = raw.ban && typeof raw.ban.id === 'number' && raw.ban.of > 0 ? raw.ban : null;
    return { maps: raw.maps, ban };
  } catch {
    return null;
  }
}

export function useMyStats(): MyStats | null {
  const [stats, setStats] = useState<MyStats | null>(null);
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- storage is only readable after mount
    setStats(readMyStats());
  }, []);
  return stats;
}

/** The brawler with the best record on the map (two wins at least), or null. */
export function bestOnMap(m: MyMap): { id: number; w: number; l: number } | null {
  let best: { id: number; w: number; l: number } | null = null;
  for (const [id, [w, l]] of Object.entries(m.b)) {
    if (w < 2) continue;
    if (!best || w - l > best.w - best.l || (w - l === best.w - best.l && w > best.w)) best = { id: Number(id), w, l };
  }
  return best;
}
