/**
 * Every Ranked map's tier list at Mythic, Legendary and Masters+, for the
 * "tier list per map" Short (2026-12-11, owner: one map, the three ranks
 * apart).
 *
 *   docker compose run --rm -T sampler node --import tsx --conditions=react-server scripts/map-tiers.ts
 *
 * Prints one JSON document on stdout for deploy/viral/make.py `maptier`:
 * three weeks of whole lineups per map and rank (computeBracketMapTiers), maps
 * in the Ranked pool now only.
 */
import { bubbleLang } from '@/lib/bubble-langs';
import { buildGameNames, nameKey } from '@/lib/game-l10n';
import { RANKED_MAP_WINDOW_DAYS, computeBracketMapTiers } from '@/lib/stats';

const RANKS = [
  ['mythic', 2],
  ['legendary', 3],
  ['pro', 4],
] as const;

const round = (n: number, digits = 4) => Number(n.toFixed(digits));

async function main() {
  type Entry = { mode: string; map: string; eventId: number | null; ranks: Record<string, unknown>; names?: Record<string, string> };
  const maps = new Map<string, Entry>();
  // One rank at a time: each is a scan of three weeks of lineups.
  for (const [key, bracket] of RANKS) {
    for (const m of await computeBracketMapTiers(bracket)) {
      const id = `${m.mode}|${m.mapName}`;
      const entry = maps.get(id) ?? { mode: m.mode, map: m.mapName, eventId: m.eventId, ranks: {} };
      entry.ranks[key] = {
        battles: m.battles,
        all: m.brawlers.map((b) => ({
          n: b.brawlerName,
          id: b.brawlerId,
          tier: b.tier,
          score: b.score,
          wr: round(b.winRate),
          use: round(b.pickRate, 5),
          battles: b.battles,
        })),
      };
      maps.set(id, entry);
    }
  }
  // The game's own name for each map, for the translated video titles.
  // (The game files directly: the site's cached reader only works in Next.)
  for (const [locale, code] of [['pt', 'pt'], ['es', 'es-419'], ['de', 'de'], ['tr', 'tr']] as const) {
    const lang = bubbleLang(code);
    if (!lang) continue;
    const names = await buildGameNames(lang.file, lang.code, [...maps.values()].map((m) => m.map)).catch(() => null);
    for (const m of maps.values()) {
      const local = names?.[nameKey(m.map)];
      if (local) m.names = { ...m.names, [locale]: local };
    }
  }
  const out = JSON.stringify({
    date: new Date().toISOString().slice(0, 10),
    days: RANKED_MAP_WINDOW_DAYS,
    maps: [...maps.values()].filter((m) => RANKS.every(([key]) => m.ranks[key])),
  });
  await new Promise<void>((resolve, reject) => process.stdout.write(out + '\n', (e) => (e ? reject(e) : resolve())));
}

main().then(
  () => process.exit(0),
  (e) => {
    console.error(e);
    process.exit(1);
  },
);
