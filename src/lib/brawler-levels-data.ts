import 'server-only';

import { cache } from 'react';

import { brawlerLevels, RANKED_DAYS_KEPT, type BrawlerLevel } from '@/lib/brawler-levels';
import { seasonFor, seasonPair } from '@/lib/player-season-data';
import { getPlayerSeasonStats } from '@/lib/stats';

/**
 * A player's brawler levels from every Ranked day the site has kept: the
 * running season and the last one as the Ranked tab reads them (the battle
 * log's newest games included), and the days before both. Once per request:
 * the profile's section and the share card ask for the same.
 */
export const playerLevels = cache(async (tag: string, playerTag: string): Promise<BrawlerLevel[]> => {
  const pair = await seasonPair();
  const oldest = new Date(Date.now() - RANKED_DAYS_KEPT * 86_400_000).toISOString().slice(0, 10);
  const [now, last, before] = await Promise.all([
    seasonFor(tag, playerTag, 'now'),
    pair.last ? seasonFor(tag, playerTag, 'last') : null,
    pair.last && pair.last.from > oldest ? getPlayerSeasonStats(tag, oldest, pair.last.from) : null,
  ]);
  // A player the sampler has not met has no days: each season is then read off
  // the same battle log, cut at the season's own dates, so no game counts twice.
  return brawlerLevels([...now.view.brawlers, ...(last?.view.brawlers ?? []), ...(before?.byBrawler ?? [])]);
});
