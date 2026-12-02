import type { Metadata } from 'next';
import Image from 'next/image';
import { RankedHeroRanks } from '@/components/ranked/ranked-hero-ranks';
import Link from 'next/link';

import { MapPreview } from '@/components/ranked/map-preview';
import { SeasonPanel } from '@/components/ranked/season-panel';
import { RankedRefresh } from '@/components/ranked/ranked-refresh';
import { RankedLadder } from '@/components/ranked/ranked-ladder';
import { RankedIcon } from '@/components/game-icons';
import { Disclosure } from '@/components/ui/disclosure';
import { RelativeTime } from '@/components/ui/relative-time';
import { currentMonth } from '@/lib/site';
import { brawlerPath } from '@/lib/slugs';
import { brawlerIconUrl, getGameModeMap, getMapMap } from '@/lib/brawlapi';
import { formatDate, formatNumber, formatPercent, humanizeMode, relativeTime, titleCaseLabel } from '@/lib/format';
import { getActiveMaps } from '@/lib/game-maps';
import { rotationKey, rotationMaps } from '@/lib/ranked-rotation';
import { getLiveSeasonNumber, getSeasonState, liveSeasonNumber, type SeasonState } from '@/lib/ranked-seasons';
import { SeasonBanner } from '@/components/season-banner';
import { getRankedMapLastSeen, getRankedRecentMaps } from '@/lib/stats';
import { slugify } from '@/lib/slugs';
import {
  getLastAggregationRun,
  getMetaIndex,
  getRankedLadder,
  getRankedComps,
  getRankedMapPicks,
  type ScoredBrawler,
  type TeamComp,
} from '@/lib/stats';
import type { BABrawler, BAGameMode, BAMap } from '@/types/brawlapi';
import type { MapConfidence, RankedMapPicks } from '@/types/stats';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getT } from '@/lib/t';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { mapNamer } from '@/lib/i18n-game';
import { YoutubeCard } from '@/components/youtube-card';
import { BubbleAppStrip } from '@/components/bubble/app-strip';

/*
 * A function, so the month is the month the page was last regenerated. With
 * the season number (2026-11-23): "ranked season 51" is how people search
 * after each reset.
 */
export async function generateMetadata(): Promise<Metadata> {
  const t = getT(requestLocale());
  const season = await getLiveSeasonNumber();
  return {
    alternates: { canonical: '/ranked' },
    title: season
      ? t('Brawl Stars Ranked Season {n}: maps and best brawlers ({v})', { n: season, v: currentMonth() })
      : t('Brawl Stars Ranked maps and best brawlers ({v})', { v: currentMonth() }),
    description: t('The best brawlers for every map in the current Ranked rotation, {v}. From sampled competitive battles, updated every few hours.', { v: currentMonth() }),
  };
}

/** Own aggregate plus artwork, so an hour is plenty. */
export const revalidate = 3600;

const CONFIDENCE_LABEL: Record<MapConfidence, string> = {
  low: 'Thin sample',
  medium: 'Building',
  high: 'Well sampled',
};

export default async function RankedPage() {
  const t = getT(requestLocale());
  const lp = (path: string) => localePath(requestLocale(), path);
  const [maps, lastSeenRows, mapMeta, modeMeta, brawlerMeta, season, lastRun, metaIndex, ladder] = await Promise.all([
    getRankedMapPicks(3),
    getRankedMapLastSeen().catch(() => []),
    getMapMap().catch(() => new Map<number, BAMap>()),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
    getSeasonState().catch(
      (): SeasonState => ({
        current: null,
        next: null,
        latest: null,
        nextStartsOn: null,
        daysUntilNext: null,
        mapPool: [],
        mapPoolSeason: null,
        source: 'fallback',
      }),
    ),
    getLastAggregationRun(),
    // The same scoring the Ranked tier list uses, for the one-sentence answer
    // in the header: this is the page answer engines send people to most.
    getMetaIndex('ranked', 7).catch(() => new Map<number, ScoredBrawler>()),
    getRankedLadder().catch(() => []),
  ]);
  // Each map's best Ranked trio, from the same cached read as the bubble's
  // Team comp tab. Keyed by the battle data's mode and map name, which is
  // what the picks above are keyed by too.
  const rankedComps = await getRankedComps().catch(() => ({ maps: [], modes: [] }));
  const trioFor = (mode: string, mapName: string): TeamComp | undefined =>
    rankedComps.maps.find((m) => m.mode === mode && m.mapName === mapName)?.comps[0];


  const top = [...metaIndex.values()]
    .filter((b) => b.tier !== null)
    .sort((a, b) => (b.metaScore ?? 0) - (a.metaScore ?? 0))
    .slice(0, 3);

  // Sampled maps are matched to the catalogue by name and mode, so a map that
  // has since left rotation simply loses its link rather than 404ing.
  const activeMaps = await getActiveMaps().catch(() => []);

  /*
   * The board is the season's published map pool, not the set of maps we
   * happen to have battles for.
   *
   * Those two drift apart at every season turnover, in both directions, and
   * for the same reason: a map only enters our data once someone we sample has
   * played it, and only leaves after four days without a sighting. So for the
   * first days of a season the board showed last season's retired maps and was
   * missing the new ones — a page titled "the current Ranked rotation" that
   * disagreed with the game.
   *
   * The wiki publishes the pool the day it changes, and this page already
   * fetches it for the season panel, so it costs nothing to make it the
   * authority on membership. Our own samples stay the authority on everything
   * else: which brawlers are strong, and how much evidence is behind that.
   */
  const key = (mode: string, map: string) => `${slugify(mode)}/${slugify(map)}`;
  const sampled = new Map(maps.map((m) => [key(m.mode, m.mapName), m]));

  /*
   * When each map was last played, including maps the rotation cut-off has
   * already dropped. This is what separates "not sampled yet" from "the game
   * rotated this out days ago" — see `getRankedMapLastSeen`.
   */
  const lastSeen = new Map(lastSeenRows.map((r) => [key(r.mode, r.mapName), r] as const));

  /*
   * The live rotation (lib/ranked-rotation): maps played in Ranked over the
   * last 36 hours, the published pool only for a mode with no recent battles.
   * The board used the wiki's pool as the authority, which on 2026-10-19
   * listed two Brawl Ball maps out of rotation and missed two live Knockout
   * maps. Modes keep the pool's order where it has them.
   */
  const recent = await getRankedRecentMaps().catch(() => []);
  const rotation = rotationMaps({ recent, pool: season.mapPool });
  const seasonNumber = liveSeasonNumber(season);
  const modeOrder = [
    ...new Set([...season.mapPool.map((e) => slugify(e.mode)), ...recent.map((r) => slugify(r.mode))]),
  ].filter((modeSlug) => rotation.has(rotationKey(modeSlug)));

  /** One mode's row on the board. */
  const board = (
    modeOrder.length > 0
      ? modeOrder.map((modeSlug) => ({ modeSlug, names: rotation.get(rotationKey(modeSlug)) ?? [] }))
      : // Nothing recent and no pool: group whatever has been sampled.
        [...new Set(maps.map((m) => slugify(m.mode)))].map((modeSlug) => ({
          modeSlug,
          names: maps
            .filter((m) => slugify(m.mode) === modeSlug)
            .map((m) => m.mapName),
        }))
  ).map(({ modeSlug, names }) => {
    // The mode id our samples use, taken from a sampled map where there is one
    // and from the map catalogue otherwise — a mode can be in the pool with
    // nothing sampled in it yet.
    const modeId =
      maps.find((m) => slugify(m.mode) === modeSlug)?.mode ??
      activeMaps.find((a) => a.modeSlug === modeSlug)?.scHash ??
      modeSlug;
    const meta = modeMeta.get(modeId.toLowerCase());

    return {
      modeSlug,
      label: meta?.name ?? humanizeMode(modeId),
      icon: meta?.imageUrl,
      accent: meta?.color ?? '#8b95b8',
      maps: names.map((name) => {
        const catalogue = activeMaps.find(
          (a) => a.modeSlug === modeSlug && a.mapSlug === slugify(name),
        );
        const picks = sampled.get(key(modeSlug, name)) ?? null;
        return {
          name: picks?.mapName ?? name,
          picks,
          /*
           * Our own battles first, then the live catalogue, then the event id
           * from the last time we saw this map.
           *
           * That third step is what gives a fully retired map its picture. The
           * catalogue only lists maps that are live in some rotation, so a map
           * out of Ranked *and* off the ladder had no entry and rendered blank
           * — while retired maps still running on the ladder kept theirs, which
           * made it look arbitrary. Brawlify's map data is keyed by event id
           * and does include retired maps.
           */
          art:
            (picks?.eventId ? mapMeta.get(picks.eventId) : undefined) ??
            catalogue?.map ??
            (() => {
              const id = lastSeen.get(key(modeSlug, name))?.eventId;
              return id ? mapMeta.get(id) : undefined;
            })(),
          href: catalogue ? `/maps/${catalogue.modeSlug}/${catalogue.mapSlug}` : null,
          lastSeen: lastSeen.get(key(modeSlug, name))?.lastSeen ?? null,
        };
      }),
    };
  });

  const onBoard = board.flatMap((row) => row.maps);
  const totalSamples = onBoard.reduce((sum, m) => sum + (m.picks?.sampleSize ?? 0), 0);
  const baseline = maps[0]?.baselineWinRate ?? 0;
  const rated = onBoard.filter((m) => (m.picks?.picks.length ?? 0) > 0).length;
  const topThreeCount = new Map<number, { name: string; n: number }>();
  for (const m of onBoard) {
    for (const p of m.picks?.picks.slice(0, 3) ?? []) {
      const e = topThreeCount.get(p.brawlerId) ?? { name: titleCaseLabel(brawlerMeta.get(p.brawlerId)?.name ?? p.brawlerName), n: 0 };
      e.n += 1;
      topThreeCount.set(p.brawlerId, e);
    }
  }
  const allRounders = [...topThreeCount.entries()]
    .map(([id, e]) => ({ id, ...e }))
    .filter((e) => e.n >= 2)
    .sort((a, b) => b.n - a.n)
    .slice(0, 5);

  /*
   * Only maps this board can actually answer for.
   *
   * Two kinds were drawn with nothing in them: maps in the season pool that
   * have never been sampled, and maps sampled too thinly for any brawler to
   * separate from the pack. Both were deliberate once — a board claiming to be
   * "the current rotation" arguably owes a card for every map in it — but in
   * use they read as broken cards, and a grid where a third of the tiles say
   * nothing teaches people to skim past the ones that do.
   *
   * The count in the header is what keeps this honest: "26 of 30 maps with a
   * pick" says plainly that four are missing, so an absent map still reads as
   * "no data yet" rather than "not in Ranked".
   */
  const shown = board
    .map((row) => ({
      ...row,
      maps: row.maps.filter((m) => (m.picks?.picks.length ?? 0) > 0),
    }))
    .filter((row) => row.maps.length > 0);

  // In-page navigation, so a visitor after one mode does not scroll past five.
  // Counts follow what is drawn rather than what is in the pool: a chip
  // promising six maps that scrolls to four is worse than no chip.
  const modeNav = shown.map((row) => ({
    mode: row.modeSlug,
    label: row.label,
    icon: row.icon,
    color: row.accent,
    count: row.maps.length,
  }));

  return (
    <div className="space-y-10">
      {/*
        Answer first.
        
        The page opened with two paragraphs of scoring methodology and then a
        full-height season panel, so on a phone the first actual recommendation
        was three screens down. Everything is still here — the sentence, the
        counts, the season, the methodology — but in the order the visit
        happens: what this is, how much evidence is behind it, which mode, then
        the picks.
      */}
      <header className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_22rem]">
        <div>
        <p className="eyebrow flex items-center gap-2 text-accent">
          <RankedIcon className="size-4" />{t('Competitive only')}</p>
        <h1 className="display text-game-stroke mt-2.5 text-3xl sm:text-4xl">{t('Ranked maps')}{seasonNumber ? ` · ${t('Season {n}', { n: seasonNumber })}` : ''}</h1>

        {/*
          The answer first, as a sentence. Measured in Umami on 2026-09-21 this
          was the page ChatGPT sent the most visitors to — 27 of its 79 — and
          what it lands on is a heading and a map grid. A plain sentence with
          names, a number and an absolute date is what an answer engine can
          quote; the grid below stays the answer for a person. Same scoring as
          the Ranked tier list, so the two pages cannot disagree.
        */}
        {top.length === 3 ? (
          <p className="mt-3 max-w-2xl text-base leading-relaxed">
            <strong>{t('{brawlerName}, {brawlerName2} and', { brawlerName: titleCaseLabel(top[0].brawlerName), brawlerName2: titleCaseLabel(top[1].brawlerName) })}{' '}{t('{brawlerName} are the best brawlers in Ranked right now', { brawlerName: titleCaseLabel(top[2].brawlerName) })}</strong>
            {lastRun ? t(' (as of {startedAt})', { startedAt: formatDate(lastRun.startedAt) }) : ''}{t(', across every map in the pool. {brawlerName} leads with a', { brawlerName: titleCaseLabel(top[0].brawlerName) })}{' '}{t('{normalizedWinRate} adjusted win rate over', { normalizedWinRate: formatPercent(top[0].normalizedWinRate) })}{' '}{t('{decidedSampleSize} decided battles. Each map below has its own answer.', { decidedSampleSize: formatNumber(top[0].decidedSampleSize) })}</p>
        ) : null}
        <p className="mt-2.5 max-w-2xl leading-relaxed text-muted">{t('The strongest brawlers on each map in the current Ranked rotation, from sampled competitive battles only.')}</p>

        {/* Everything needed to judge the numbers below, on one line. */}
        <ul className="mt-4 flex flex-wrap items-center gap-1.5">
          <Fact tone="brand">{formatNumber(totalSamples)}{' '}{t('Ranked battles')}</Fact>
          {lastRun ? (
            <Fact>{t('Sampled')}{' '}
              <RelativeTime
                iso={lastRun.startedAt}
                fallback={relativeTime(lastRun.startedAt)}
              />
            </Fact>
          ) : null}
          {onBoard.length > 0 ? (
            <Fact>{t('{rated} of {length} maps with a pick', { rated: rated, length: onBoard.length })}</Fact>
          ) : null}
        </ul>
        <Link href={lp('/ranked/stats')} prefetch={false} className="reward-tile mt-4 flex max-w-2xl items-center gap-4 p-4">
          <RankedIcon className="size-9 shrink-0" />
          <span className="min-w-0">
            <span className="display block text-lg text-white">{t('Bans, kills and damage by rank')}</span>
            <span className="block text-sm text-white/75">{t('The most banned brawlers on every map, and who kills, dies and deals damage the most.')}</span>
          </span>
        </Link>
        </div>
        {/* The top three at each rank (2026-11-11), filling the empty half. */}
        <RankedHeroRanks brawlerMeta={brawlerMeta} />
      </header>
      {/* The first week of a Ranked season (2026-11-19); nothing otherwise. */}
      <SeasonBanner className="mt-6" mapsLink={false} />

      {/* Which season it is decides which maps are in the pool at all, so it
          leads. Compressed to a summary row with the detail folded, which is
          what lets it sit here without costing a screen: the old full-height
          panel in this position pushed the first recommendation below the fold
          on a phone. */}
      <SeasonPanel
        state={season}
        mapHref={(mode, map) => {
          // Wiki names are the game's display names, which slug to the same
          // segments our own map routes use — but only link the ones we can
          // actually resolve, so a renamed or retired map is plain text rather
          // than a 404.
          const match = activeMaps.find(
            (entry) =>
              entry.mapSlug === slugify(map) && entry.modeSlug === slugify(mode),
          );
          return match ? `/maps/${match.modeSlug}/${match.mapSlug}` : null;
        }}
      />

      {/* The November 2026 rules change, under the season it applies to. */}
      <RankedRefresh nextReset={season.nextStartsOn} />

      {/* Safe on most maps: top three on the most maps in the pool (2026-11-11). */}
      {allRounders.length >= 3 ? (
        <section className="card p-5 sm:p-6">
          <h2 className="display text-xl leading-none sm:text-2xl">{t('Safe on most maps')}</h2>
          <p className="mt-1.5 text-sm text-muted">{t('The brawlers in the top three on the most Ranked maps this season.')}</p>
          <ol className="mt-4 grid grid-cols-2 gap-2.5 sm:grid-cols-3 lg:grid-cols-5">
            {allRounders.map(({ id, name, n }) => (
              <li key={id} className="flex items-center gap-2.5 rounded-xl bg-surface-2/50 px-3 py-2.5">
                <Image src={brawlerMeta.get(id)?.imageUrl ?? brawlerIconUrl(id)} alt="" width={40} height={40} unoptimized className="size-10 shrink-0 rounded-lg border-2 border-ink bg-surface-3" />
                <span className="min-w-0">
                  <span className="block truncate text-sm font-bold">{name}</span>
                  <span className="block text-xs text-muted">{t('Top 3 on {n} of {total} maps', { n, total: rated })}</span>
                </span>
              </li>
            ))}
          </ol>
        </section>
      ) : null}

      {modeNav.length > 1 ? (
        <nav aria-label={t('Jump to a mode')} className="-mx-4 px-4 sm:mx-0 sm:px-0">
          <ul className="flex gap-2 overflow-x-auto pb-1">
            {modeNav.map(({ mode, label, icon, count, color }) => (
              <li key={mode}>
                <a
                  href={lp(`#mode-${mode}`)}
                  className="inline-flex min-h-11 shrink-0 items-center gap-2 rounded-xl border border-border bg-surface px-3 text-sm font-semibold transition-colors hover:border-brand/50"
                >
                  {icon ? (
                    <Image
                      src={icon}
                      alt=""
                      width={20}
                      height={20}
                      className="size-5 shrink-0 object-contain"
                      unoptimized
                    />
                  ) : null}
                  <span style={{ color }}>{t(label)}</span>
                  <span className="text-xs tabular-nums text-muted">{count}</span>
                </a>
              </li>
            ))}
          </ul>
        </nav>
      ) : null}

      {shown.length === 0 ? (
        <div className="card card-glow mx-auto max-w-xl p-8 text-center">
          <h2 className="display text-game-stroke text-xl">{t('Collecting map data')}</h2>
          <p className="mt-2 text-sm leading-relaxed text-muted">{t('Map data fills in over the next day or two.')}</p>
          <Link
            href={lp('/tier-list/ranked')}
            className="mt-6 inline-flex rounded-lg border border-border px-4 py-2 text-sm font-medium text-muted transition-colors hover:border-brand/50 hover:text-foreground"
          >{t('See the Ranked tier list')}</Link>
        </div>
      ) : (
        shown.map((row) => (
          <section
            key={row.modeSlug}
            aria-labelledby={`mode-${row.modeSlug}`}
            id={`mode-${row.modeSlug}`}
            className="scroll-anchor"
          >
            <h2
              id={`mode-${row.modeSlug}-heading`}
              className="display text-game-stroke mb-4 flex items-center gap-2.5 text-2xl sm:text-3xl"
            >
              {row.icon ? (
                <Image
                  src={row.icon}
                  alt=""
                  width={32}
                  height={32}
                  className="size-8 shrink-0 object-contain"
                  unoptimized
                />
              ) : null}
              <span style={{ color: row.accent }}>{t(row.label)}</span>
            </h2>

            <ul className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {row.maps.map((entry) => (
                <li key={`${row.modeSlug}-${entry.name}`}>
                  {/* `shown` has already dropped every map without picks, so
                      each card here has something to say. */}
                  <MapCard
                    map={entry.picks!}
                    trio={trioFor(entry.picks!.mode, entry.picks!.mapName)}
                    art={entry.art}
                    modeLabel={row.label}
                    accent={row.accent}
                    brawlerMeta={brawlerMeta}
                    mapHref={entry.href}
                  />
                </li>
              ))}
            </ul>
          </section>
        ))
      )}

      {/* After the map picks, because a reader arriving from "best brawlers
          for <map>" wants the answer first — but before the methodology,
          because this is a finding rather than a footnote. */}
      {/* These map picks inside the game, from the bubble (2026-12-02). */}
      <BubbleAppStrip from="ranked" />

      <RankedLadder ladder={ladder} />

      <YoutubeCard />

      <Disclosure summary={t('How these picks are chosen')}>
        <p>{t('Ranked battles only, no trophy ladder games.')}</p>
        {onBoard.length > 0 ? (
          <p className="mt-2">{t('Each map is compared with the {baseline} Ranked average.', { baseline: formatPercent(baseline) })}{rated < onBoard.length
              ? t(' {v} of {length} maps do not have enough battles yet.', { v: onBoard.length - rated, length: onBoard.length })
              : ''}
          </p>
        ) : null}
        <p className="mt-2">{t('The map list follows the season’s official pool. A new map gets its picks a day or two after it enters.')}</p>
      </Disclosure>
    </div>
  );
}

/** One fact from the data row under the title. */
function Fact({
  children,
  tone = 'plain',
}: {
  children: React.ReactNode;
  tone?: 'plain' | 'brand';
}) {
  return (
    <li
      className={`rounded-lg px-2.5 py-1.5 text-xs font-semibold ${
        tone === 'brand'
          ? 'bg-brand/15 text-brand'
          : 'border border-border bg-surface-2/60 text-muted'
      }`}
    >
      {children}
    </li>
  );
}

async function MapCard({
  map,
  trio,
  art,
  modeLabel,
  accent,
  brawlerMeta,
  mapHref,
}: {
  map: RankedMapPicks;
  /** The map's best Ranked trio, when it has enough teams to name one. */
  trio?: TeamComp;
  art?: BAMap;
  modeLabel: string;
  accent: string;
  brawlerMeta: Map<number, BABrawler>;
  mapHref: string | null;
}) {
  const nm = await mapNamer();
  const t = getT(requestLocale());
  const lp = (path: string) => localePath(requestLocale(), path);
  return (
    <article className="card flex h-full flex-col overflow-hidden">
      {/* The map itself gets the top of the card, drawn whole rather than
          cropped: a Brawl Stars map is read by its layout, and the old
          faded-and-cropped banner made every card look alike. */}
      <MapPreview
        imageUrl={art?.imageUrl}
        mapName={nm(map.mapName)}
        modeLabel={modeLabel}
        accent={accent}
      />

      <div className="border-y border-border px-3.5 py-3">
        <div className="flex items-start justify-between gap-3">
          <h3 className="display min-w-0 flex-1 truncate text-base leading-tight">
            {/* The card is a summary; the map's own page is the full ranking,
                the layout at size and the answer to the search that brings
                people here. Absent when the map is out of rotation, since
                there is no page to send them to. */}
            {mapHref ? (
              <Link href={lp(mapHref)} className="hover:text-brand">
                {nm(map.mapName)}
              </Link>
            ) : (
              map.mapName
            )}
          </h3>
          {/* Deliberately quiet at "low": a caveat should not be the brightest
              thing on the card, and right now every map carries one. It picks
              up the mode colour once the map has earned it. */}
          <span
            className="label-game shrink-0 rounded-md px-1.5 py-0.5 text-xs"
            style={
              map.confidence === 'low'
                ? { color: 'var(--muted)', background: 'var(--surface-2)' }
                : { color: accent, background: `color-mix(in srgb, ${accent} 16%, transparent)` }
            }
          >
            {CONFIDENCE_LABEL[map.confidence]}
          </span>
        </div>
        <p className="label-game mt-1.5 text-xs text-muted">{t('{sampleSize} ranked battles · {brawlersSeen} brawlers seen', { sampleSize: formatNumber(map.sampleSize), brawlersSeen: map.brawlersSeen })}</p>
      </div>

      {map.picks.length === 0 ? (
        /* Naming a "best pick" the sample cannot support is worse than naming
           none, so a thin map says so instead of ranking noise. */
        <p className="flex-1 px-3.5 py-4 text-xs leading-relaxed text-muted">{t('No brawler is clearly above average here yet. The map has been sampled')}{' '}{t('{sampleSize} times, spread across', { sampleSize: formatNumber(map.sampleSize) })}{' '}{map.brawlersSeen}{' '}{t('brawlers. Not enough for any one of them to separate from the pack.')}</p>
      ) : (
        <ol className="flex-1 divide-y divide-border">
          {map.picks.map((pick, index) => {
            const meta = brawlerMeta.get(pick.brawlerId);
            // Positive means the brawler does better here than it does in
            // Ranked overall, which is the only genuinely map-specific claim
            // on the card.
            const edge = pick.score - pick.overallScore;

            return (
              <li key={pick.brawlerId}>
                <Link
                  href={lp(brawlerPath(pick.brawlerId, pick.brawlerName))}
                  title={t('{brawlerName}: {winRate} raw win rate over {decidedSampleSize} sampled Ranked battles on this map, against {overallScore} adjusted form over {overallSampleSize} Ranked battles overall', { brawlerName: pick.brawlerName, winRate: formatPercent(pick.winRate), decidedSampleSize: pick.decidedSampleSize, overallScore: formatPercent(pick.overallScore), overallSampleSize: formatNumber(pick.overallSampleSize) })}
                  className="row-interactive flex items-center gap-2.5 px-3.5 py-2.5"
                >
                  {/* A podium, not a list index. Three rows ranked against
                      each other is exactly the shape a medal reads on, and the
                      colour does the ordering at a glance so the eye does not
                      have to parse digits to find the top pick. */}
                  <span
                    aria-hidden
                    className={`grid size-5 shrink-0 place-items-center rounded-full text-[10px] font-black tabular-nums ${
                      index === 0
                        ? 'bg-brand text-brand-ink'
                        : index === 1
                          ? 'bg-surface-3 text-foreground'
                          : index === 2
                            ? 'bg-[#8a5a2b] text-[#ffe6c7]'
                            : 'text-muted'
                    }`}
                  >
                    {index + 1}
                  </span>
                  <Image
                    src={meta?.imageUrl ?? brawlerIconUrl(pick.brawlerId)}
                    alt=""
                    width={34}
                    height={34}
                    className={`size-[34px] shrink-0 rounded-lg bg-surface-2 ${
                      index === 0 ? 'ring-1 ring-brand/50' : ''
                    }`}
                    loading="lazy"
                    unoptimized
                  />
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-sm font-semibold capitalize">
                      {pick.brawlerName.toLowerCase()}
                    </span>
                    {/* Sample size is never hidden: on a per-map split it is
                        the difference between a signal and a coin flip. */}
                    <span className="block text-xs tabular-nums text-muted">{t('{decidedSampleSize} battles here', { decidedSampleSize: pick.decidedSampleSize })}</span>
                  </span>
                  <span className="shrink-0 text-right">
                    {/* The adjusted score, not the raw rate: ranking is by
                        adjusted score, and printing the raw one makes the
                        column read as mis-sorted whenever a five-battle
                        sample had a flattering record. */}
                    <span className="block text-xs font-bold tabular-nums text-victory">
                      {formatPercent(pick.score)}
                    </span>
                    {/* Signed both ways. A pick can still be worth listing
                        while doing slightly worse here than it does in Ranked
                        generally, and hiding that half of the comparison was
                        what made the column unreadable. */}
                    <span
                      className={`block text-xs tabular-nums ${
                        edge >= 0.005 ? 'text-victory/80' : 'text-muted'
                      }`}
                    >
                      {edge >= 0.005 ? '+' : edge <= -0.005 ? '−' : '±'}{t('{v} vs usual', { v: Math.abs(edge * 100).toFixed(1) })}</span>
                  </span>
                </Link>
              </li>
            );
          })}
        </ol>
      )}

      {/* The best three to take together here: the bubble's Team comp, one
          line per map, so the page answers both "who" and "with whom". */}
      {trio ? (
        <div className="mt-auto flex items-center gap-2.5 border-t border-border/70 bg-surface-2/40 px-4 py-2.5">
          <span className="label-game shrink-0 text-xs text-muted">{t('Best trio')}</span>
          <span className="flex shrink-0 -space-x-1.5">
            {trio.brawlerIds.map((id) => (
              <Image
                key={id}
                src={brawlerMeta.get(id)?.imageUrl ?? brawlerIconUrl(id)}
                alt={brawlerMeta.get(id)?.name ?? ''}
                width={28}
                height={28}
                className="size-7 rounded-md border-2 border-surface bg-surface-2"
                loading="lazy"
                unoptimized
              />
            ))}
          </span>
          <span className="min-w-0 flex-1 truncate text-xs text-muted">
            {trio.brawlerIds.map((id) => titleCaseLabel(brawlerMeta.get(id)?.name ?? `#${id}`)).join(' · ')}
          </span>
          <span className="shrink-0 text-xs font-bold tabular-nums text-victory">
            {formatPercent(trio.winRate)}
          </span>
        </div>
      ) : null}
    </article>
  );
}
