import type { Metadata } from 'next';

import { BalanceProvider } from '@/components/bubble/panel-balance';
import type { DraftBrawler } from '@/components/bubble/panel-draft';
import type { PanelComp, PanelModeComps } from '@/components/bubble/panel-comps';
import { PanelI18nProvider, PanelRoot, PanelText } from '@/components/bubble/panel-i18n';
import { PanelShell } from '@/components/bubble/panel-shell';
import type { PanelEntry, PanelMap, PanelMode } from '@/components/bubble/panel-tiers';
import { PanelUpdate } from '@/components/bubble/panel-update';
import { PanelPlayTest } from '@/components/bubble/panel-play-test';
import { BUBBLE_APP, BUBBLE_CHANGELOG, PLAY_TEST } from '@/lib/bubble-app';
import { PanelSupport } from '@/components/bubble/panel-support';
import { getGameModeMap, brawlerIconUrl, modeLabel } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { titleCase } from '@/lib/format';
import {
  getBrawlerStatsForWindow,
  getSkillEdge,
  getFilterableModes,
  getRankedComps,
  getRankedMapPicks,
  getRankedRecentMaps,
  getMetaMovers,
  getRankedEloRates,
  scoreBrawlers,
  type TeamComp,
} from '@/lib/stats';
import type { BABrawler, BAGameMode } from '@/types/brawlapi';
import { getSeasonState, runningSeason } from '@/lib/ranked-seasons';
import { panelTrend } from '@/lib/meta-changes';
import { rotationKey, rotationMaps } from '@/lib/ranked-rotation';

/**
 * The bubble's panel: the Ranked tier list, filterable by mode.
 *
 * A separate route rather than `/tier-list/ranked` in a WebView, for two
 * reasons. Reading `searchParams` to strip chrome would opt the route out of
 * caching entirely — the trap that cost this project a month of Vercel
 * allowance — and 360x520dp is not a narrow phone but a different medium. The
 * site's header, hero, controls and footer are most of that window, so the
 * panel would open on chrome and make the reader scroll to reach the answer.
 *
 * The tier list is the whole page. A live-rotation strip sat under it for a
 * while and was cut: the rotation is already on screen behind the overlay, in
 * the game itself, so the panel was spending a third of a short window telling
 * the reader something they were looking at.
 */

/** The tier list's own data moves with the sampler, not faster. */
export const revalidate = 600;

/** Matches the site's Ranked list: seven days, competitive battles only. */
const WINDOW_DAYS = 7;

export const metadata: Metadata = {
  title: 'Live picks',
  // One bounded URL showing data that already has an indexable home on
  // /tier-list/ranked. `noindex` rather than a robots.txt block: a crawler has
  // to fetch a page to read the directive, and at one URL that fetch is not a
  // cost worth engineering around.
  robots: { index: false, follow: false },
};

export default async function BubblePanelPage() {
  /*
   * Which modes are worth offering, asked before the stats are fetched.
   *
   * The same source the site's tier list uses, so the two cannot disagree
   * about which modes have enough competitive data to split by. A mode nobody
   * plays in Ranked would otherwise get a chip that opens on an empty list.
   */
  const filterable = await getFilterableModes(30, 150, 'ranked').catch(() => []);
  const modeKeys = filterable.map((entry) => entry.mode);

  const [allRows, perMode, brawlerMeta, modeMeta, mapPicks, rankedComps] = await Promise.all([
    getBrawlerStatsForWindow(WINDOW_DAYS, undefined, 'ranked').catch(() => []),
    // Each of these is cached independently, and the site's own per-mode pages
    // read the same entries — so the panel usually warms nothing of its own.
    Promise.all(
      modeKeys.map((mode) =>
        getBrawlerStatsForWindow(WINDOW_DAYS, mode, 'ranked').catch(() => []),
      ),
    ),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    /*
     * Per-map picks, which are the point of the panel mid-draft.
     *
     * A mode is too coarse to draft on: Ranked hands you one map out of that
     * mode's pool and the answer moves with it.
     *
     * Twenty deep, ten shown. A Ranked draft removes up to six to bans and
     * five to picks before it reaches you, so a list of ten can be entirely
     * gone by your turn -- which is exactly when the panel is open. The panel
     * still shows ten and reveals the rest on request, so the common case
     * stays short.
     *
     * The cost is payload, and it was measured rather than assumed: at ten
     * deep the whole page was 31.5 KB gzipped across 26 maps and 260 picks.
     * Every mode's list is serialised up front so the filter can switch
     * without a request, which is the thing worth protecting on mobile data.
     */
    getRankedMapPicks(20).catch(() => []),
    // The Team comp tab: Ranked trios per map, with each mode's as fallback.
    // Eight per list, three ids and three numbers each, so every mode and map
    // travels with the page for the same reason the picks do.
    getRankedComps().catch(() => ({ maps: [], modes: [] })),
  ]);

  /**
   * Trimmed to what the panel draws.
   *
   * Every mode's list is serialised into the page so the filter can switch
   * without a request. The full stat rows carry far more than four fields, and
   * carrying all of them across seven modes would put hundreds of kilobytes
   * into an overlay opened on mobile data.
   */
  // Fetched once for the whole panel: the same correction the site's tier list
  // applies, so the overlay and the page can never disagree about a score.
  const edges = await getSkillEdge('ranked').catch(() => undefined);

  const shape = (rows: Awaited<ReturnType<typeof getBrawlerStatsForWindow>>): PanelEntry[] =>
    scoreBrawlers(rows, 'ranked', edges)
      .filter((entry) => entry.tier !== null)
      .sort((a, b) => (b.metaScore ?? 0) - (a.metaScore ?? 0))
      .map((entry) => ({
        brawlerId: entry.brawlerId,
        brawlerName: entry.brawlerName,
        metaScore: entry.metaScore,
        tier: entry.tier!,
        imageUrl: brawlerMeta.get(entry.brawlerId)?.imageUrl ?? brawlerIconUrl(entry.brawlerId),
      }));

  /** Ranked maps grouped by the mode they belong to. */
  const mapsByMode = new Map<string, PanelMap[]>();
  for (const map of mapPicks) {
    const bucket = mapsByMode.get(map.mode) ?? [];
    bucket.push({
      mapName: map.mapName,
      mode: map.mode,
      picks: map.picks.map((pick) => ({
        brawlerId: pick.brawlerId,
        brawlerName: pick.brawlerName,
        imageUrl:
          brawlerMeta.get(pick.brawlerId)?.imageUrl ?? brawlerIconUrl(pick.brawlerId),
        score: pick.score,
        overallScore: pick.overallScore,
        battles: pick.decidedSampleSize,
        // For the ban list: banning a brawler nobody takes wastes the ban, so
        // the reader needs how strong it is AND how likely it is to be there.
        pickRate: pick.pickRate,
      })),
    });
    mapsByMode.set(map.mode, bucket);
  }
  /*
   * The live rotation decides which maps are listed (lib/ranked-rotation:
   * what has been played in Ranked over the last 36 hours, the published pool
   * only for a mode with no recent battles); our picks fill them in. On
   * 2026-10-19 the panel was missing Goldarm Gulch and Flowing Springs, two
   * of Knockout's six live maps, because it trusted the wiki's pool.
   * A rotation map without enough data for picks is still listed, with the
   * panel's "fills in as more battles are sampled" note.
   */
  const [season, recent] = await Promise.all([
    getSeasonState().catch(() => null),
    getRankedRecentMaps().catch(() => []),
  ]);
  const running = runningSeason(season);
  const rotation = rotationMaps({ recent, pool: season?.mapPool ?? [] });
  if (rotation.size > 0) {
    for (const mode of modeKeys) {
      const live = rotation.get(rotationKey(mode));
      if (!live) {
        mapsByMode.set(mode, []);
        continue;
      }
      const bucket = mapsByMode.get(mode) ?? [];
      const listed = live.map(
        (name) =>
          bucket.find((m) => rotationKey(m.mapName) === rotationKey(name)) ?? { mapName: name, mode, picks: [] },
      );
      mapsByMode.set(mode, listed);
    }
  }

  // Alphabetical, so a map keeps its position between openings. Ranking the
  // chips by sample size would move them under the reader's thumb.
  for (const bucket of mapsByMode.values()) {
    bucket.sort((a, b) => a.mapName.localeCompare(b.mapName));
  }

  /*
   * Every brawler, for the draft board's picker.
   *
   * Not the tier list's entries: those exclude anything below the sample floor,
   * and a brawler nobody has enough data on is still a brawler the enemy can
   * pick. A board that cannot represent the draft in front of you is worse than
   * no board.
   */
  const roster: DraftBrawler[] = [...brawlerMeta.values()]
    .map((b) => ({
      brawlerId: b.id,
      brawlerName: titleCase(b.name),
      imageUrl: b.imageUrl ?? brawlerIconUrl(b.id),
      cls: b.class?.name || undefined,
    }))
    .sort((a, b) => a.brawlerName.localeCompare(b.brawlerName));

  const toComp = (c: TeamComp): PanelComp => ({
    brawlers: c.brawlerIds.map((id) => ({
      brawlerId: id,
      brawlerName: titleCase(brawlerMeta.get(id)?.name ?? `#${id}`),
      imageUrl: brawlerMeta.get(id)?.imageUrl ?? brawlerIconUrl(id),
    })),
    winRate: c.winRate,
    edge: c.edge,
    battles: c.battles,
  });
  const comps: Record<string, PanelModeComps> = {};
  for (const m of rankedComps.modes) {
    comps[m.mode] = { mode: m.comps.map(toComp), maps: {} };
  }
  for (const m of rankedComps.maps) {
    const entry = (comps[m.mode] ??= { mode: [], maps: {} });
    entry.maps[m.mapName] = m.comps.map(toComp);
  }

  /*
   * Every game mode's name and art, keyed by the battle log's lower-cased mode
   * (aliases included, so `airHockey` finds Brawl Hockey), for the player
   * card's form-by-mode chips: a player's last games are not limited to the
   * modes the Meta tab lists.
   */
  // "≈ N wins" in the player drawer, and the Meta tab's few trend arrows.
  const [eloRates, movers] = await Promise.all([
    getRankedEloRates().catch(() => ({})),
    getMetaMovers(7).catch(() => []),
  ]);
  const trend = panelTrend(movers);

  const modeArt: Record<string, { label: string; icon: string | null }> = {};
  for (const [key, mode] of modeMeta) {
    const nameKey = mode.name.toLowerCase().replace(/\s+/g, '');
    if (key === nameKey && mode.scHash && mode.scHash.toLowerCase() !== key) continue;
    modeArt[key] = { label: mode.name, icon: mode.imageUrl ?? null };
  }

  const modes: PanelMode[] = [
    // No maps on the combined list: the full pool is around thirty, which is
    // more chips than this window can show without becoming the whole panel.
    { key: null, label: 'All', icon: null, entries: shape(allRows), maps: [] },
    ...modeKeys.map((mode, index) => ({
      key: mode,
      label: modeLabel(modeMeta, mode),
      icon: modeMeta.get(mode.toLowerCase())?.imageUrl ?? null,
      entries: shape(perMode[index]),
      maps: mapsByMode.get(mode) ?? [],
    })),
  ].filter((mode) => mode.key === null || mode.entries.length > 0 || mode.maps.length > 0);

  return (
    <>
      {/*
        The site chrome is hidden for this route only.

        The root layout renders the header and footer around every page, and a
        layout cannot know which child is rendering without a route-group
        refactor that would touch every route on the site. One scoped rule is
        the smaller change, and it fails safe: if it ever stops matching, the
        panel shows the site's own header rather than breaking.
      */}
      <style>{`
        body > div > header, body > div > footer { display: none !important; }
        body > div > main { padding: 0 !important; max-width: none !important; }
        /* App 2.0 draws this row itself and says so before the first paint (panel-host-bar). */
        html[data-hd] [data-panel-account] { display: none !important; }
      `}</style>

      {/* The language is applied in the client: this page is one cached URL
          for every player, so it renders in English and the provider swaps in
          the chosen language's strings and the game's own names. */}
      <PanelI18nProvider><BalanceProvider>
      <PanelRoot>
        {/* Above the list, because an out-of-date app is the one thing here
            that the numbers below cannot tell you about themselves. */}
        <PanelUpdate
          latestVersion={BUBBLE_APP.version}
          latestVersionCode={BUBBLE_APP.versionCode}
          storeUrl={PLAY_TEST.listingUrl}
          changes={BUBBLE_CHANGELOG}
        />
        {/* The Google Play closed test, while it is recruiting (PLAY_TEST). */}
        {PLAY_TEST.open ? <PanelPlayTest /> : null}

        {modes[0].entries.length === 0 ? (
          <p className="px-2 py-8 text-center text-sm text-muted">
            <PanelText k="page.empty" />
          </p>
        ) : (
          <PanelShell
            modes={modes}
            roster={roster}
            windowDays={WINDOW_DAYS}
            comps={comps}
            modeArt={modeArt}
            eloRates={eloRates}
            trend={trend}
            // Under the Meta list only (2026-12-15): it explains a number the other tabs do not show.
            footer={
              <p data-panel-footer className="px-2 pb-2 pt-4 text-center text-[11px] leading-relaxed text-muted">
                <PanelText k="page.footer" />
              </p>
            }
            season={
              running
                ? {
                    number: running.number,
                    endsOn: running.endsOn,
                    trial: running.brawlers.map((b) => ({ name: b.name, imageUrl: brawlerIconUrl(b.id) })),
                  }
                : null
            }
          />
        )}

        {/* Donation ask, site build only (see the component). */}
        <PanelSupport />
      </PanelRoot>
      </BalanceProvider></PanelI18nProvider>
    </>
  );
}
