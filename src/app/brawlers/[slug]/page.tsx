import type { Metadata } from 'next';
import { ArrowLeft } from 'lucide-react';
import Image from 'next/image';
import Link from 'next/link';
import { AdsterraNative } from '@/components/ads/site-ads';
import { ShareImageButton } from '@/components/share-image-button';
import { Suspense, type CSSProperties } from 'react';

import { BrawlerLeaderboard } from '@/components/brawlers/brawler-leaderboard';
import { BrawlerSkins } from '@/components/brawlers/brawler-skins';
import { BrawlerMatchups } from '@/components/brawlers/brawler-matchups';
import { BrawlerSplits } from '@/components/brawlers/brawler-splits';
import { BrawlerByRank, byRankCells } from '@/components/brawlers/brawler-by-rank';
import { BrawlerCombat, brawlerCombatOf } from '@/components/brawlers/brawler-combat';
import { BrawlerHeroStats } from '@/components/brawlers/brawler-hero-stats';
import { BrawlerLiveMaps, livePicksFor } from '@/components/brawlers/brawler-live-maps';
import { liveSlots } from '@/lib/live-slots';
import { BrawlerTrend } from '@/components/brawlers/brawler-trend';
import { BuildAndUpgrades } from '@/components/brawlers/build-upgrades';
import { RecommendedBuild } from '@/components/brawlers/recommended-build';
import { BubbleAppStrip } from '@/components/bubble/app-strip';
import { JsonLd, breadcrumbSchema, faqSchema } from '@/components/seo/structured-data';
import { cache } from 'react';
import { notFound, permanentRedirect } from 'next/navigation';

import { ErrorState } from '@/components/ui/error-state';
import { getRankNumbers } from '@/lib/ranked-numbers-data';
import { SectionHeading } from '@/components/ui/section-heading';
import { TableSkeleton } from '@/components/ui/skeletons';
import {
  ClassIcon,
  CombatStatIcon,
  HyperchargeIcon,
  PrestigeIcon,
  TrophyIcon,
} from '@/components/game-icons';
import {
  brawlerModelUrl,
  existingAccessoryArt,
  getBrawler,
  getGameModeMap,
  hasBrawlerModel,
  rarityColor,
  realBrawlerClass,
} from '@/lib/brawlapi';
import { formatDate, formatNumber, formatPercent, humanizeMode, ordinal, titleCase } from '@/lib/format';
import {
  combatStatLabels,
  getBrawlerWiki,
  getGearDescriptions,
  wikiPageUrl,
} from '@/lib/brawler-wiki';
import { getBrawlerArtMap, getBrawlerCatalog } from '@/lib/brawler-catalog';
import { getBalanceEvents } from '@/lib/release-notes';
import { fankitBody, fankitHypercharge, fankitSkin } from '@/lib/fankit';
import { fankitGeneric } from '@/lib/fankit-icons';
import { getWikiAbilityArt, getWikiModel } from '@/lib/wiki-art';
import { getUpcomingBrawlers, type UpcomingBrawler } from '@/lib/announced';
import { UpcomingBrawlerPage } from '@/components/brawlers/upcoming-brawler';
import { currentMonth } from '@/lib/site';
import { getActiveMaps } from '@/lib/game-maps';
import { getEventRotation, getOfficialBrawlers } from '@/lib/bs-api';
import { slugify } from '@/lib/slugs';
import {
  MIN_SAMPLE_FOR_TIER,
  TIER_COLOR,
  assignTier,
  getBrawlerAbilityChoices,
  getBrawlerBuffies,
  getBrawlerBuild,
  getBrawlerPairings,
  getBrawlerSplits,
  getLastAggregationRun,
  getBrawlerStat,
  getLatestBrawlerStats,
  getBrawlerTrend,
  getBrawlerSkins,
  getIndexablePairs,
  getMetaIndex,
  getMetaMovers,
  normalizeWinRate,
} from '@/lib/stats';
import type { BAAccessory, BABrawler, BAGameMode } from '@/types/brawlapi';
import type { MetaMover } from '@/types/stats';
import type { BSAccessory } from '@/types/brawlstars';
import { getT } from '@/lib/t';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';

interface PageProps {
  params: Promise<{ slug: string }>;
}

/**
 * Resolves the URL segment to a brawler.
 *
 * Accepts both forms on purpose. `/brawlers/brock` is the canonical path and
 * the one every internal link and the sitemap now emit, but `/brawlers/16000003`
 * is what was indexed and shared for months, so it still resolves — the page
 * permanently redirects it rather than 404ing a live URL.
 */
type Resolved =
  | { kind: 'ok'; id: number; slug: string; numeric: boolean }
  /** The catalogue is readable and has no such brawler. A real 404. */
  | { kind: 'unknown' }
  /** The catalogue could not be read, so absence proves nothing. */
  | { kind: 'unavailable' }
  /**
   * Revealed but not shipped, so the catalogue is right not to have it.
   *
   * The page exists on purpose: in the hours after a reveal people search the
   * name and almost nothing has been published, and this becomes the real
   * brawler page the moment it ships.
   */
  | { kind: 'upcoming'; brawler: UpcomingBrawler };

async function resolveBrawler(handle: string): Promise<Resolved> {
  const asId = Number(handle);
  const catalog = await getBrawlerCatalog().catch(() => null);

  if (Number.isFinite(asId) && handle.trim() !== '') {
    if (!catalog) {
      /*
       * No catalogue means no slug to redirect to. Serving the page at its
       * numeric URL is right here — redirecting an id to itself is an
       * infinite loop, which is what this branch used to do.
       */
      return { kind: 'ok', id: asId, slug: String(asId), numeric: false };
    }

    const entry = catalog.byId.get(asId);
    if (!entry) return { kind: 'unknown' };
    return { kind: 'ok', id: asId, slug: slugify(entry.name), numeric: true };
  }

  const entry = catalog?.bySlug.get(slugify(handle));
  if (entry) {
    return { kind: 'ok', id: entry.id, slug: slugify(entry.name), numeric: false };
  }
  if (!catalog) return { kind: 'unavailable' };

  // Not in the catalogue may mean not released yet rather than not a brawler.
  const upcoming = await getUpcomingBrawlers([...catalog.byId.values()].map((b) => b.name)).catch(
    () => [] as UpcomingBrawler[],
  );
  const pending = upcoming.find((b) => slugify(b.name) === slugify(handle));
  if (pending) return { kind: 'upcoming', brawler: pending };

  return { kind: 'unknown' };
}

/**
 * Rendered on demand, never pre-rendered: each page makes a ranking call, and
 * doing that once per brawler during a build risks tripping the API rate limit.
 *
 * Six hours rather than the day this used to be. The page cache is the binding
 * constraint on freshness — a shorter TTL on the wiki fetch underneath it does
 * nothing while the HTML itself is a day old — and a day is the wrong window
 * for two things on this page: combat stats, which move on balance-patch day
 * and are most wrong exactly when they matter most, and our own win rates,
 * which the sampler already recomputes four to six times a day.
 *
 * The cost is one ranking call per brawler per regeneration: ~430 a day across
 * the roster against the ~4,200 the sampler already makes, and only for pages
 * someone actually opens.
 *
 * Declared as three hours rather than six because that is what it resolves to:
 * `READ_CACHE_SECONDS` is three hours and a route takes its revalidate from the
 * shortest-lived cache inside it. Worth stating, because the budget above was
 * fiction until 2026-08-25 — `getBrawlerRankings` used the 120s default, which
 * pinned every page here to a two-minute cycle and the ranking calls with it.
 */
export const revalidate = 7200;

/*
 * Empty on purpose, and load-bearing.
 *
 * A dynamic segment with `revalidate` but no `generateStaticParams` at all is
 * not ISR — Next renders it fresh on every request, and the build marks it
 * `ƒ (Dynamic)`. Returning an empty array is what the framework documents as
 * "all paths at runtime": nothing is generated during the build, and the first
 * visitor to a path renders it into the cache that everyone after them is
 * served from, until `revalidate` expires.
 *
 * Which is exactly the shape this page wanted. The note above about not
 * pre-rendering still holds — no ranking call happens at build time — but the
 * ranking call now happens once per brawler per six hours instead of once per
 * request, and a crawler walking all 106 no longer costs 106 renders a pass.
 */
export async function generateStaticParams() {
  return [];
}

/*
 * `generateMetadata` and the page body want the same rows — the snippet quotes
 * the build the page renders. Both run inside one request, so caching here
 * means the second caller pays nothing rather than the queries running twice.
 */
const brawlerStat = cache(getBrawlerStat);
const brawlerBuild = cache(getBrawlerBuild);
const abilityChoicesFor = cache(getBrawlerAbilityChoices);

/**
 * "Rocket Laces gadget and More Rockets star power", from what owners bought.
 *
 * Drawn from players who own exactly one of a pair, which is a measurement of
 * a decision rather than of ownership — see `getBrawlerAbilityChoices`. Null
 * when nothing is clearly ahead, so the snippet never invents a recommendation.
 */
function buildSentence(
  name: string,
  choices: Awaited<ReturnType<typeof getBrawlerAbilityChoices>>,
  accessories: Map<number, string>,
): string | null {
  if (!choices) return null;

  const pick = (rows: { itemId: number; share: number }[]) =>
    rows.length > 1 ? accessories.get(rows[0].itemId) : undefined;

  const gadget = pick(choices.gadgets);
  const starPower = pick(choices.starPowers);
  // Whole sentences rather than "the X gadget" fragments, so each language
  // can put the item names where its grammar wants them.
  const t = getT(requestLocale());
  if (gadget && starPower) {
    return t('Most {name} owners buy the {gadget} gadget and the {starPower} star power first.', {
      name,
      gadget: titleCase(gadget),
      starPower: titleCase(starPower),
    });
  }
  if (gadget) return t('Most {name} owners buy the {gadget} gadget first.', { name, gadget: titleCase(gadget) });
  if (starPower) return t('Most {name} owners buy the {starPower} star power first.', { name, starPower: titleCase(starPower) });
  return null;
}

/**
 * Balance changes shown, newest first.
 *
 * A brawler can carry ninety of them going back to 2017; the recent ones are
 * what tells a reader whether the numbers above just moved.
 */
const BALANCE_CHANGES_SHOWN = 8;

export async function generateMetadata({ params }: PageProps): Promise<Metadata> {
  const t = getT(requestLocale());
  const { slug } = await params;
  const resolved = await resolveBrawler(slug);

  if (resolved.kind === 'upcoming') {
    const b = resolved.brawler;
    const kind = [b.rarityName, b.className].filter(Boolean).join(' ');
    return {
      title: t('{name}: the new Brawl Stars brawler ({v})', { name: b.name, v: currentMonth() }),
      description: t('{name} is a new{v} brawler revealed for Brawl Stars and not yet released. Stats, gadgets and star powers as they are announced.', { name: b.name, v: kind ? ` ${kind}` : '' }),
      alternates: { canonical: `/brawlers/${slugify(b.name)}` },
    };
  }

  if (resolved.kind !== 'ok') return { title: t('Brawler') };

  const brawlerId = resolved.id;
  const brawler = await getBrawler(brawlerId).catch(() => undefined);

  /*
   * A brawler the artwork mirror does not have yet is named from the
   * catalogue and its abilities from the game API, as the page body does
   * (below). This used to return a bare "Brawler" title with no canonical:
   * on 2026-11-03 the three newest brawlers' pages, nine with /es and /pt,
   * were all "Brawler · BrawlZone" with the site's generic description.
   */
  let name: string;
  let accessoryList: { id: number; name: string }[];
  if (brawler) {
    name = titleCase(brawler.name);
    accessoryList = [...brawler.starPowers, ...brawler.gadgets];
  } else {
    const [catalogue, official] = await Promise.all([
      getBrawlerCatalog().catch(() => null),
      getOfficialBrawlers()
        .then((r) => r.items)
        .catch(() => []),
    ]);
    const entry = catalogue?.byId.get(brawlerId);
    if (!entry) return { title: t('Brawler') };
    const live = official.find((b: { id: number }) => b.id === brawlerId);
    name = titleCase(entry.name);
    accessoryList = [...(live?.starPowers ?? []), ...(live?.gadgets ?? [])];
  }

  const [stat, choices] = await Promise.all([brawlerStat(brawlerId), abilityChoicesFor(brawlerId)]);
  const adjusted = stat
    ? normalizeWinRate(stat.winRate, stat.baselineWinRate, stat.decidedSampleSize)
    : null;

  const accessories = new Map(accessoryList.map((a) => [a.id, a.name]));

  /*
   * The snippet has to answer the query in its first clause.
   *
   * The flavour text used to be the description and carries no search intent
   * at all — "Edgar believes nobody understands him" answers nothing anyone
   * typed. The query is "brock build", so the build leads, then the number
   * that makes it more than an opinion: ours is measured across sampled
   * players rather than voted on.
   *
   * Written as the answer itself ("Amber build: X gadget + Y star power")
   * rather than the page's prose sentence: on 2026-10-22 Bing had the Griff,
   * Wendy and Amber pages at positions 7-8 for "<name> build" with 214
   * impressions and 2 clicks, under a snippet that read like a paragraph.
   */
  const pick = (rows: { itemId: number; share: number }[] | undefined) =>
    rows && rows.length > 1 ? accessories.get(rows[0].itemId) : undefined;
  const gadget = pick(choices?.gadgets);
  const starPower = pick(choices?.starPowers);
  const recommendation =
    gadget && starPower
      ? t('{name} build: {gadget} gadget + {starPower} star power, the pick of most owners.', {
          name,
          gadget: titleCase(gadget),
          starPower: titleCase(starPower),
        })
      : gadget
        ? t('{name} build: {gadget} gadget, the pick of most owners.', { name, gadget: titleCase(gadget) })
        : starPower
          ? t('{name} build: {starPower} star power, the pick of most owners.', { name, starPower: titleCase(starPower) })
          : null;
  const performance =
    stat && adjusted !== null
      ? t('{rate} adjusted win rate over {battles} real battles.', {
          rate: formatPercent(adjusted),
          battles: formatNumber(stat.decidedSampleSize),
        })
      : null;

  /*
   * The generic last sentence only when it still fits: Google shows about 155
   * characters, and at 240 it was cutting off mid-sentence after the two parts
   * that carry the page's actual answer (seen in the 2026-10-16 audit).
   */
  const lead = [recommendation, performance].filter(Boolean).join(' ');
  const tail = t('Gears, best modes and maps, updated daily.');
  // A brawler with no data yet (just released) has no lead; the bare tail was
  // the same nameless sentence on every such page.
  const description = !lead
    ? t('{name} in Brawl Stars: gadgets, star powers, gears, best modes and maps, updated daily.', { name })
    : lead.length + tail.length + 1 <= 160 ? `${lead} ${tail}` : lead;

  return {
    /*
     * Built to match the query rather than to describe the page. "Best <name>
     * build in Brawl Stars" is what gets typed, and the month is the freshness
     * signal every page outranking us carries — see `currentMonth`. What a
     * build is made of follows the date, so the words searchers add ("amber
     * gadget", "griff star power") are in the title too.
     */
    title: t('Best {name} build in Brawl Stars ({v}): gadget and star power', { name: name, v: currentMonth() }),
    description,
    alternates: { canonical: `/brawlers/${resolved.slug}` },
    /*
     * No sampled battles yet (a brawler just released): the page is mostly
     * "Not enough battles yet", the empty kind an AdSense reviewer counts
     * against a site (2026-11-23, Rey and Ruby), so it stays out of the index
     * until data arrives. Only when the stats read itself works, so a failed
     * read never hides every brawler; the sitemap applies the same rule.
     */
    ...(!stat && (await getLatestBrawlerStats().catch(() => [])).length > 0 ? { robots: { index: false, follow: true } } : {}),
    openGraph: {
      title: t('{name} build and stats, {v}', { name: name, v: currentMonth() }),
      description,
    },
  };
}

export default async function BrawlerDetailPage({ params }: PageProps) {
  const t = getT(requestLocale());
  const lp = (path: string) => localePath(requestLocale(), path);
  const { slug } = await params;
  const resolved = await resolveBrawler(slug);

  /*
   * A real 404, not a page that says "not found" with a 200 beside it.
   *
   * The slug space is unbounded — every typo and every stale link is a URL —
   * so soft-404ing them would put an indexable page behind each one. Only for
   * `unknown`: when the catalogue itself is unreachable, absence proves
   * nothing and telling a crawler the brawler is gone would be a lie.
   */
  if (resolved.kind === 'upcoming') {
    return <UpcomingBrawlerPage brawler={resolved.brawler} />;
  }

  if (resolved.kind === 'unknown') notFound();

  if (resolved.kind === 'unavailable') {
    return (
      <ErrorState
        code="upstreamDown"
        title={t('Brawler data unavailable')}
        detail={t('The brawler catalogue is not responding, so this page cannot be resolved. Try again shortly.')}
        backHref="/brawlers"
        backLabel={t('Back to brawlers')}
      />
    );
  }

  /*
   * One canonical URL per brawler, permanently.
   *
   * A 308 rather than a canonical tag alone: the numeric paths are already
   * indexed and shared, and consolidating them onto the slug is the point of
   * moving. `permanentRedirect` throws, so nothing below it runs.
   */
  if (resolved.numeric) permanentRedirect(localePath(requestLocale(), `/brawlers/${resolved.slug}`));

  const brawlerId = resolved.id;
  let brawler = await getBrawler(brawlerId).catch(() => undefined);

  /*
   * The artwork mirror is not allowed to decide whether a brawler exists.
   *
   * This page used to bail the moment `getBrawler` came back empty, which made
   * the mirror a hard dependency for a page whose facts come from three other
   * places. On 2026-09-01 that took both brand-new brawlers offline: the game
   * API listed them, the wiki had their stats, artwork and every ability name,
   * the catalogue held them with a real id — and the page still said "no
   * brawler exists with that id", on the two highest-traffic pages of the
   * month.
   *
   * The mirror stays the preferred source, because it is complete for
   * everything already released and its shapes are richer. But when it has
   * nothing, the page is now assembled from the catalogue (name, artwork,
   * class and rarity, wiki-backed) and the official API (star powers and
   * gadgets), and renders degraded rather than not at all.
   */
  let wikiModel: string | null = null;

  if (!brawler) {
    const [catalogue, official] = await Promise.all([
      getBrawlerCatalog().catch(() => null),
      getOfficialBrawlers()
        .then((r) => r.items)
        .catch(() => []),
    ]);
    const entry = catalogue?.byId.get(brawlerId);
    const live = official.find((b: { id: number }) => b.id === brawlerId);

    if (entry) {
      /*
       * Keyed on the brawler's real name, not the URL slug, and so fetched
       * only once the catalogue has supplied it. `titleCase` capitalises after
       * a hyphen, so a slug round-trips correctly for `8-bit` and wrongly for
       * every two-word name there is — `el-primo` becomes `El-Primo`, which
       * matches no file on the wiki. Today's un-mirrored brawlers are both one
       * word, so the bug was invisible and would have surfaced on whichever
       * future release happened to have a space in its name.
       */
      const [abilityArt, model, cdnStarPowers, cdnGadgets] = await Promise.all([
        getWikiAbilityArt(entry.name).catch(() => ({ gadgets: [], starPowers: [] })),
        getWikiModel(entry.name).catch(() => null),
        Promise.all((live?.starPowers ?? []).map((a: { id: number }) => existingAccessoryArt('starPower', a.id).catch(() => null))),
        Promise.all((live?.gadgets ?? []).map((a: { id: number }) => existingAccessoryArt('gadget', a.id).catch(() => null))),
      ]);
      wikiModel = model;

      /*
       * Icons come from the wiki, paired by index. The game API lists gadgets
       * and star powers in the order the wiki numbers its files, and an empty
       * src renders as an empty box — which is what this page showed on
       * launch day, four blank squares beside four real ability names.
       * The CDN's own icon comes first when it already has the file (it
       * matches every other brawler's page), then the wiki's; until either
       * publishes one (Rey and Ruby, 2026-11-03), the Fan Kit's generic
       * gadget or star power mark stands in.
       */
      const accessory =
        (cdn: (string | null)[], art: string[], generic: string | null) =>
        (a: { id: number; name: string }, i: number): BAAccessory => ({
          id: a.id,
          name: a.name,
          description: '',
          descriptionHtml: '',
          imageUrl: cdn[i] ?? art[i] ?? generic ?? '',
          released: true,
        });

      brawler = {
        id: entry.id,
        name: entry.name,
        imageUrl: entry.imageUrl,
        description: '',
        class: { id: 0, name: entry.className ?? '' },
        rarity: { id: 0, name: entry.rarityName ?? '', color: entry.rarityColor ?? '#8b95b8' },
        starPowers: (live?.starPowers ?? []).map(accessory(cdnStarPowers, abilityArt.starPowers, fankitGeneric('starpower'))),
        gadgets: (live?.gadgets ?? []).map(accessory(cdnGadgets, abilityArt.gadgets, fankitGeneric('gadget'))),
        // Unused by this page; present to satisfy the mirror's shape.
        avatarId: 0,
        hash: '',
        path: '',
        fankit: '',
        released: true,
        version: 0,
        link: '',
        imageUrl2: entry.imageUrl,
        imageUrl3: entry.imageUrl,
      } as BABrawler;
    }
  }

  if (!brawler) {
    return (
      <ErrorState
        code="notFound"
        title={t('Brawler not found')}
        detail={t('No brawler exists with that id.')}
        backHref="/brawlers"
        backLabel={t('Back to brawlers')}
      />
    );
  }

  // Sequential database reads keep the page to a single connection.
  const stat = await brawlerStat(brawlerId);
  const lastRun = await getLastAggregationRun().catch(() => null);
  const build = await brawlerBuild(brawlerId);

  // The official catalogue is the authority on which kit belongs to whom, and
  // it is also the only place gear names appear.
  const official = await getOfficialBrawlers()
    .then((r) => r.items.find((b) => b.id === brawlerId))
    .catch(() => undefined);

  const gearNames = new Map((official?.gears ?? []).map((g) => [g.id, g.name]));
  const starPowers = ownedBy(brawler.starPowers, official?.starPowers);
  const gadgets = ownedBy(brawler.gadgets, official?.gadgets);
  const gears = official?.gears ?? [];
  const hyperCharges = official?.hyperCharges ?? [];
  // Combat stats and resolved ability text. Nothing else publishes these —
  // see lib/brawler-wiki. Null costs the sections that use it, not the page.
  const metaIndex = await getMetaIndex('ranked', 7);
  const catalog = await getBrawlerCatalog();
  const catalogEntry = catalog.byId.get(brawlerId);
  /*
   * "Who is the 107th brawler?" is a real query and it means the newest one.
   * Released brawlers count up in id order, so the size of the released set
   * is the newest brawler's ordinal. Claimed only for the newest: an older
   * brawler's position would have to survive withdrawals (Buzz Lightyear) and
   * out-of-order ids, and a wrong number in an FAQ is worse than none.
   */
  const released = catalog.current;
  const newestId = Math.max(...released.map((b) => b.id));
  const newestOrdinal = brawlerId === newestId ? ordinal(released.length) : null;
  const wiki = await getBrawlerWiki(brawler.name).catch(() => null);
  // One page for the whole game, so this is shared across every brawler.
  const gearText = await getGearDescriptions().catch(() => new Map<string, string>());
  const buffies = await getBrawlerBuffies(brawlerId);
  // Which star power and gadget people actually buy first, from players who
  // own exactly one of the pair.
  const abilityChoices = await abilityChoicesFor(brawlerId);

  // Where the brawler is strong, how it has moved, and who it beats. All three
  // degrade to empty on their own, so a missing database costs sections rather
  // than the page.
  const splits = await getBrawlerSplits(brawlerId);
  const trend = await getBrawlerTrend(brawlerId);
  /*
   * Only worth fetching when there is a chart to annotate: this walks the last
   * two months of Supercell's blog, and a brawler with no trend has nothing to
   * mark. Degrades to no marks rather than no chart.
   */
  const balanceEvents =
    trend.length >= 3 ? await getBalanceEvents(brawler.name).catch(() => []) : [];
  // Fetched together: the matchup rows need to know which of their pairs the
  // sitemap actually claims, so a non-indexable one can be nofollowed rather
  // than quietly widening the crawlable set. See BrawlerMatchups.
  const [pairings, indexable, skins] = await Promise.all([
    getBrawlerPairings(brawlerId),
    getIndexablePairs(),
    getBrawlerSkins(brawlerId),
  ]);
  const indexablePairs = new Set(indexable.map(([a, b]) => (a < b ? `${a}:${b}` : `${b}:${a}`)));

  // Maps come and go from rotation; a split naming a retired one still has a
  // real record behind it, so the row stays and only the link is dropped.
  const activeMaps = await getActiveMaps().catch(() => []);
  const modeMeta = await getGameModeMap().catch(() => new Map<string, BAGameMode>());
  const brawlerMeta = await getBrawlerArtMap().catch(() => new Map<number, BABrawler>());

  const normalizedWinRate = stat
    ? normalizeWinRate(stat.winRate, stat.baselineWinRate, stat.decidedSampleSize)
    : null;
  // Tier and meta score come from the same scoring pass the tier lists use, so
  // the chip here cannot disagree with the chip there. Falls back to scoring
  // this brawler's own row when it is not in the index at all.
  const scored = metaIndex.get(brawlerId);
  const tier =
    scored?.tier ??
    (stat && stat.decidedSampleSize >= MIN_SAMPLE_FOR_TIER ? assignTier(normalizedWinRate) : null);
  const metaScore = scored?.metaScore ?? null;
  // Its place in this week's Ranked list, beside the score (2026-11-11).
  const metaRated = [...metaIndex.values()]
    .filter((s) => s.metaScore !== null)
    .sort((a, b) => (b.metaScore ?? 0) - (a.metaScore ?? 0));
  const metaPlace = metaRated.findIndex((s) => s.brawlerId === brawlerId) + 1;
  const pickPlace =
    [...metaIndex.values()]
      .filter((s) => s.usageRate !== null)
      .sort((a, b) => (b.usageRate ?? 0) - (a.usageRate ?? 0))
      .findIndex((s) => s.brawlerId === brawlerId) + 1;
  const mover = (await getMetaMovers(7).catch(() => [] as MetaMover[])).find((m) => m.brawlerId === brawlerId) ?? null;
  // Live trophy maps, cached as long as the page itself: the default 120 s
  // would pin this whole route to two-minute renders (AGENTS.md trap 2).
  const live = liveSlots(await getEventRotation(revalidate).catch(() => []));
  const livePicks = livePicksFor(live, splits.maps, activeMaps);
  const rankCells = await byRankCells(brawlerId);
  const combat = brawlerCombatOf(brawlerId, await getRankNumbers('all').catch(() => null));
  const jumps = [
    { id: 'build', label: t('Build') },
    ...(livePicks.length > 0 ? [{ id: 'play-now', label: t('Play now') }] : []),
    ...(combat?.row ? [{ id: 'numbers', label: t('Kills and bans') }] : []),
    ...(rankCells ? [{ id: 'by-rank', label: t('By rank') }] : []),
    ...(splits.modes.length > 0 || splits.maps.length > 0 ? [{ id: 'maps', label: t('Best maps') }] : []),
    ...(pairings ? [{ id: 'matchups', label: t('Matchups') }] : []),
    { id: 'players', label: t('Top players') },
    ...(skins.length > 0 ? [{ id: 'skins', label: t('Skins') }] : []),
  ];


  // Cleaned at the source now — see `rarityColor` — so this only picks the
  // value up. It is interpolated into `color-mix()` below, which a malformed
  // colour would take down along with the whole header wash.
  const accent = rarityColor(brawler.rarity?.color);
  /*
   * The mirror's render where it has one, the wiki's where it does not. Both
   * are full-body cut-outs on transparent ground and render identically; the
   * square portrait tile below is now only for a brawler neither source has
   * drawn yet.
   */
  /*
   * The wiki render is fetched whenever the mirror has no model, not only when
   * the mirror has no *brawler*.
   *
   * That distinction broke Cosmo and Vince the day the mirror added them: the
   * lookup lived inside the un-mirrored fallback below, so the moment they
   * appeared in the payload the fallback stopped running and the render went
   * with it — while `/model/` still 404s. Metadata and artwork arrive
   * separately, and this has to key on the artwork.
   */
  // Supercell's own render from the Fan Kit comes first (lib/fankit); the
  // mirror and the wiki are only asked when it has none.
  const fankitModel = fankitBody(brawler.id);
  // This brawler's own hypercharge badge from the Fan Kit, else the generic one.
  const hyperchargeArt = fankitHypercharge(brawler.id, 64);
  const hasModel = fankitModel ? false : await hasBrawlerModel(brawler.id);
  const modelSrc =
    fankitModel ??
    (hasModel ? brawlerModelUrl(brawler.id) : (wikiModel ?? (await getWikiModel(brawler.name).catch(() => null))));
  const name = titleCase(brawler.name);

  /*
   * The answer, in one sentence, under the heading.
   *
   * The same sentence the meta description carries, made visible: build
   * first, then the measured number, then the date. It was already the
   * snippet Google shows; it is now also the first thing a reader meets and
   * the thing an answer engine can quote. Umami on 2026-09-21 had ChatGPT as
   * the largest outside referrer, and a page that states its answer in prose
   * with a date is the kind it cites.
   */
  const lead = [
    buildSentence(
      name,
      abilityChoices,
      new Map([...brawler.starPowers, ...brawler.gadgets].map((a) => [a.id, a.name])),
    ),
    stat && normalizedWinRate !== null
      ? t('{name} has a {rate} adjusted win rate and {pick} pick rate over {battles} sampled battles{tier}{date}.', {
          name,
          rate: formatPercent(normalizedWinRate),
          pick: formatPercent(stat.usageRate),
          battles: formatNumber(stat.decidedSampleSize),
          tier: tier ? t(', {tier} tier in Ranked', { tier }) : '',
          date: lastRun ? t(', as of {date}', { date: formatDate(lastRun.startedAt) }) : '',
        })
      : null,
  ]
    .filter(Boolean)
    .join(' ');

  // "Unknown" is a real value upstream, not a missing one: unclassified
  // brawlers come back as `{ id: 0, name: "Unknown" }`, and a chip reading
  // "Unknown" says less than no chip at all.
  // The artwork source says "Unknown" for every recent brawler; the wiki
  // infobox has the real class, and that page is already fetched above.
  const className =
    realBrawlerClass(brawler.class?.name) ??
    wiki?.stats.className ??
    null;
  const rarityName =
    (brawler.rarity?.name && brawler.rarity.name !== 'Unknown' ? brawler.rarity.name : null) ??
    wiki?.stats.rarityName ??
    null;
  const isLegacy = catalogEntry?.status === 'legacy';
  const statLabels = combatStatLabels(wiki?.stats.attackLabel, wiki?.stats.superLabel);

  // A buffie is named for the ability type it upgrades, so each one is listed
  // against the gadget or star power it actually changes.
  const buffieEffects: { kind: string; ability: string; effect: string }[] = [];
  for (const [kind, items] of [
    ['Gadget', gadgets],
    ['Star power', starPowers],
  ] as const) {
    for (const item of items) {
      const effect = wiki?.abilities.get(slugify(item.name))?.buffie;
      if (effect) buffieEffects.push({ kind, ability: item.name, effect });
    }
  }
  if (wiki?.hypercharge?.buffie) {
    buffieEffects.push({
      kind: 'Hypercharge',
      ability: wiki.hypercharge.name,
      effect: wiki.hypercharge.buffie,
    });
  }

  // Built from what the page renders, never in addition to it: a FAQ block
  // that only exists in the markup is the thing Google demotes sites for, and
  // it would also be a lie to the reader.
  const faq = [
    {
      question: t('Is {name} good in Brawl Stars?', { name: name }),
      answer:
        stat && normalizedWinRate !== null
          ? t('{name} has a {normalizedWinRate} adjusted win rate and a {usageRate} pick rate over {decidedSampleSize} sampled decided battles{v}.', { name: name, normalizedWinRate: formatPercent(normalizedWinRate), usageRate: formatPercent(stat.usageRate), decidedSampleSize: formatNumber(stat.decidedSampleSize), v: tier ? `, which puts it in ${tier} tier` : '' })
          : t('Not enough battles for {name} yet to give a win rate.', { name: name }),
    },
    ...(splits.modes.length > 0
      ? [
          {
            question: t('What is the best mode for {name}?', { name: name }),
            answer: t('{name} performs best in {mode}, with a {winRate} raw win rate over {decidedSampleSize} sampled battles there.', { name: name, mode: humanizeMode(splits.modes[0].mode), winRate: formatPercent(splits.modes[0].winRate), decidedSampleSize: formatNumber(splits.modes[0].decidedSampleSize) }),
          },
        ]
      : []),
    ...(splits.maps.length > 0 && splits.maps[0].mapName
      ? [
          {
            question: t('What is the best map for {name}?', { name: name }),
            answer: t('{mapName} ({mode}) is where {name} has the strongest sampled record, at {winRate} over {decidedSampleSize} battles.', { mapName: splits.maps[0].mapName, mode: humanizeMode(splits.maps[0].mode), name: name, winRate: formatPercent(splits.maps[0].winRate), decidedSampleSize: formatNumber(splits.maps[0].decidedSampleSize) }),
          },
        ]
      : []),
    ...(pairings && pairings.weakAgainst.length > 0
      ? [
          {
            question: t('What counters {name}?', { name: name }),
            answer: t('{v} pull {name} furthest below its own {baseline} average in sampled team battles.', { v: pairings.weakAgainst
              .slice(0, 3)
              .map((p) => titleCase(brawlerMeta.get(p.brawlerId)?.name ?? `#${p.brawlerId}`))
              .join(
                ', ',
              ), name: name, baseline: formatPercent(pairings.baseline) }),
          },
        ]
      : []),
    // Two questions Search Console showed the site ranking for on 2026-09-21
    // without a click to show for it — "who is the 107 brawler" and "which
    // brawler is an ice cone salesman". The biography is already on the page;
    // this is the same fact in the form the question takes.
    ...(brawler.description
      ? [
          {
            question: t('Who is {name} in Brawl Stars?', { name: name }),
            answer: newestOrdinal
              ? t('{name} is the newest brawler in Brawl Stars and the {newestOrdinal} to be released. {description}', { name: name, newestOrdinal: newestOrdinal, description: brawler.description })
              : brawler.description,
          },
        ]
      : []),
    {
      question: t('What star powers and gadgets does {name} have?', { name: name }),
      answer: t('{name} has {v} as star powers and {v2} as gadgets.', { name: name, v: listOf(starPowers.map((a) => titleCase(a.name))), v2: listOf(gadgets.map((a) => titleCase(a.name))) }),
    },
  ];

  return (
    <div className="space-y-8">
      <JsonLd
        data={breadcrumbSchema([
          { name: 'Brawlers', path: '/brawlers' },
          { name, path: `/brawlers/${resolved.slug}` },
        ])}
      />
      <JsonLd data={faqSchema(faq)} />

      <Link
        href={lp('/brawlers')}
        className="inline-flex items-center gap-2 text-sm font-medium text-muted transition-colors hover:text-foreground"
      >
        <ArrowLeft className="size-4" />{t('All brawlers')}</Link>

      {/* The rarity colour used to be a one-pixel rule, which made a hundred
          brawler pages look like one template with a different portrait. It now
          washes the header and tints the portrait's plate, so an Epic reads as
          purple at a glance and a Legendary as gold. */}
      <header className="card card-glow relative overflow-hidden">
        <span className="block h-1 w-full" style={{ background: accent }} />
        <span
          aria-hidden
          className="pointer-events-none absolute inset-0"
          style={{
            background: `radial-gradient(120% 90% at 12% 0%, color-mix(in srgb, ${accent} 26%, transparent) 0%, transparent 62%)`,
          }}
        />
        <div className="relative flex flex-wrap items-center gap-5 p-5 sm:gap-6 sm:p-6">
          {/*
            The full-body render, from whichever source has one. This card is
            the full content width and used to spend it on a 144px square: the
            page about a brawler never showed the brawler.

            Resolved above: the mirror is probed with `hasBrawlerModel`, the
            same check the home page's podium uses, and the wiki answers for
            what it has not published yet. Lit from the accent behind it so the
            cut-out has a ground rather than floating on the card.
          */}
          {modelSrc ? (
            <div className="relative shrink-0">
              <span
                aria-hidden
                className="absolute inset-x-2 bottom-2 top-6 rounded-full opacity-40 blur-2xl"
                style={{ background: accent }}
              />
              <Image
                src={modelSrc}
                alt={brawler.name}
                width={320}
                height={380}
                sizes="(max-width: 640px) 11rem, 16rem"
                className="relative h-44 w-44 select-none object-contain object-bottom drop-shadow-[0_18px_28px_rgba(0,0,0,0.6)] sm:h-64 sm:w-64"
                priority
                unoptimized
              />
            </div>
          ) : (
            <Image
              /* The catalogue's portrait, not the mirror's: `getBrawlerArtMap`
                 has already probed whether the mirror's file exists and
                 substituted the wiki's where it does not. Reading
                 `brawler.imageUrl` straight from the payload is what put a
                 404ing URL on this page. */
              src={brawlerMeta.get(brawler.id)?.imageUrl ?? brawler.imageUrl}
              alt={brawler.name}
              width={144}
              height={144}
              sizes="(max-width: 640px) 128px, 144px"
              className="size-28 shrink-0 rounded-2xl object-contain sm:size-36"
              style={{
                background: `color-mix(in srgb, ${accent} 14%, transparent)`,
                boxShadow: `inset 0 0 0 1px color-mix(in srgb, ${accent} 28%, transparent)`,
              }}
              priority
              unoptimized
            />
          )}

          {/*
            `basis` is what keeps the pills readable on a phone: below about
            15rem of space the whole text column wraps under the portrait and
            gets the full card width, instead of four pills queueing up in the
            160px left beside a 112px portrait.
          */}
          <div className="min-w-0 flex-1 basis-60">
            {/*
              One tier badge in the game's style, and rarity and class as
              plain text beside it (2026-10-30). It was four pills in a row,
              five with Legacy, which read as a template's tag cloud. The
              score keeps its own line so "4.8/10" still says what it is.
            */}
            <div className="flex items-center gap-3.5">
              {tier ? (
                <span
                  className="tier-badge"
                  style={{ '--tier': TIER_COLOR[tier] } as CSSProperties}
                  title={t('{tier} tier', { tier: tier })}
                >
                  <span aria-hidden className="display text-game-stroke text-4xl leading-none">{tier}</span>
                  <span className="sr-only">{t('{tier} tier', { tier: tier })}</span>
                </span>
              ) : null}
              <div className="min-w-0 space-y-1">
                <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm font-bold">
                  <span style={{ color: accent }}>{t(rarityName ?? 'Brawler')}</span>
                  {className ? (
                    <span className="inline-flex items-center gap-1.5 text-muted">
                      <ClassIcon name={className} className="size-4" />
                      {t(className)}
                    </span>
                  ) : null}
                  {isLegacy ? (
                    <span className="text-muted" title={t('No longer available in the game. This page is kept for its history.')}>{t('Legacy')}</span>
                  ) : null}
                </p>
                {metaScore !== null ? (
                  /* Same scoring pass the Ranked tier list uses, so the number
                     here cannot disagree with the number there. */
                  <p
                    className="text-sm text-muted"
                    title={t('Win rate and pick rate combined, out of 10')}
                  >{t('Meta score')}{' '}<span className="font-bold tabular-nums text-foreground">{metaScore.toFixed(1)}</span>/10{metaPlace > 0 ? (
                    <>
                      {' · '}
                      <span className="font-bold tabular-nums text-foreground">#{metaPlace}</span>{' '}
                      {t('of {n} in Ranked this week', { n: metaRated.length })}
                    </>
                  ) : null}</p>
                ) : null}
              </div>
            </div>

            {/* Cased in the markup, not by CSS. The lowercase name under a
                `capitalize` class looked right and read to a crawler as
                "griff" — while the title promised "Best Griff build". Search
                Console on 2026-09-21: 74 of 267 queries were "best <name>
                build", landing on these pages at position 17-60. The visible
                heading now says what the title says. */}
            <h1 className="display text-game-stroke mt-4 text-4xl leading-tight sm:text-5xl">
              {name} {t('build, stats and matchups')}
            </h1>

            {lead ? <p className="mt-3 max-w-2xl leading-relaxed">{t(lead)}</p> : null}

            {/* The brawler as a story image: Ranked tier, best maps, matchups. */}
            <ShareImageButton
              src={`/brawlers/${slug}/story`}
              fileName={`brawlzone-${slug}.png`}
              kind="brawler"
              className="mt-3"
            />

            {/* The in-game tagline, which the artwork mirror does not carry.
                Both titles live below the biography now. */}
            {/* Desktop only: on a phone it pushed the build -- the answer the
                page's title promises -- below the first screen. The same
                text is the FAQ's "Who is <name>?" answer further down. */}
            <p className="mt-2.5 hidden max-w-2xl leading-relaxed text-muted sm:block">
              {t(brawler.description)}
            </p>

            {/* Both titles a brawler carries, presented as titles.
                Published nowhere else — not in the game API, not in the
                artwork mirror — so the wiki is the only source for either.

                The trophy title used to render above the biography as an
                italic quote, on the reading that it was the brawler's own
                line. It is not: it is the title unlocked at 1,000 trophies,
                and styling it as flavour text hid the one of the two a player
                is most likely to have actually earned. The prestige title is
                still the rarer of the pair, which is why it keeps its own
                icon rather than sharing the trophy. */}
            {wiki?.stats.title || wiki?.stats.prestigeTitle ? (
              <div className="mt-3 flex flex-wrap items-center gap-x-5 gap-y-1.5 text-sm text-muted">
                {wiki?.stats.title ? (
                  <p className="inline-flex items-center gap-2">
                    <TrophyIcon className="size-4" />{t('Title')}<span className="font-bold text-foreground">{t(wiki.stats.title)}</span>
                  </p>
                ) : null}
                {wiki?.stats.prestigeTitle ? (
                  <p className="inline-flex items-center gap-2">
                    <PrestigeIcon total={1} className="size-4" />{t('Prestige title')}<span className="font-bold text-foreground">{wiki.stats.prestigeTitle}</span>
                  </p>
                ) : null}
              </div>
            ) : null}
          </div>
        </div>
              {/*
          The build, inside the hero. It was a one-line strip under this card,
          read as a footnote; this is the answer the page's title promises, so
          it sits in the first screen as four icon cards. The full breakdown,
          with sample sizes and caveats, is still the "Build & upgrades"
          section below.
        */}
        {/* The page's numbers and the brawler at a glance (2026-11-11). */}
        <BrawlerHeroStats
          winRate={normalizedWinRate}
          pickRate={stat?.usageRate ?? null}
          pickPlace={pickPlace}
          combat={combat}
          metaPlace={metaPlace}
          metaTotal={metaRated.length}
          mover={mover}
          splits={splits}
          pairings={pairings}
          brawlerMeta={brawlerMeta}
          modeMeta={modeMeta}
          activeMaps={activeMaps}
        />
        {build ? (
          <div className="relative border-t border-border/70 p-4 sm:px-6">
            <RecommendedBuild
              build={build}
              meta={official ?? undefined}
              gearNames={gearNames}
              variant="hero"
            />
          </div>
        ) : null}
      </header>

      {/* Shortcuts to the sections below (2026-11-11); only ones that rendered. */}
      <nav aria-label={t('On this page')} className="-mx-4 flex gap-2 overflow-x-auto px-4 pb-1 sm:mx-0 sm:flex-wrap sm:overflow-visible sm:px-0">
        {jumps.map((j) => (
          <a key={j.id} href={`#${j.id}`} className="bz-chip inline-flex min-h-10 shrink-0 items-center px-3.5 text-sm hover:text-white">
            {j.label}
          </a>
        ))}
      </nav>

      {/* Where to play it now, and how it holds up rank by rank (2026-11-11). */}
      <BrawlerLiveMaps name={name} picks={livePicks} modeMeta={modeMeta} />
      <BrawlerCombat name={name} data={combat} modeMeta={modeMeta} />
      <BrawlerByRank cells={rankCells} name={name} />

      {/* The answer the page title promises, before the biography and the stat
          grid. A summary of the Build & upgrades section below, which keeps
          every sample size and caveat. */}


      {wiki && wiki.stats.health ? (
        <section>
          <SectionHeading
            title={t('Combat stats')}
            subtitle={t('Power 1 values from the wiki, before gears and star powers. Health and damage double at Power 11; reload, range and speed do not change.')}
          />
          <dl className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
            {(
              [
                ['Health', wiki.stats.health, 'health', true],
                /* The infobox labels these two independently and often gives
                   them the same words, so the grid used to print "Damage per
                   bullet" twice with different numbers under it. See
                   `combatStatLabels`. The gold Super mark carries the same
                   distinction a second way, in colour. */
                [statLabels.attack, wiki.stats.attack, 'damage', true],
                [statLabels.super, wiki.stats.super, 'super-damage', true],
                // These three do not scale with Power Level, so they carry no
                // Power 11 figure. Printing one would be the same mistake the
                // heading used to make, one row further down.
                ['Reload', wiki.stats.reload, 'cooldown', false],
                ['Range', wiki.stats.attackRange, 'ranged', false],
                ['Speed', wiki.stats.movementSpeed, 'speed', false],
              ] as const
            )
              // Not every brawler has every stat: a super that deals no direct
              // damage has no super damage, and the infobox simply omits it.
              .filter(([, value]) => Boolean(value))
              .map(([label, value, stat, scales]) => {
                const { main, hint } = splitStat(value!);
                return (
                  <div key={label} className="card p-3">
                    {/* Wraps rather than truncates: the qualified damage
                        labels are the longest text on the card, and clipping
                        one to "Main attack damage per…" puts the ambiguity
                        straight back. So the label gets the full width and the
                        mark sits with the number, which is always short. */}
                    <dt className="label-game text-xs leading-tight text-muted">
                      {t(label)}
                    </dt>
                    <dd className="mt-1.5 flex items-center gap-2">
                      <CombatStatIcon stat={stat} className="size-6 shrink-0" />
                      <span className="min-w-0 text-lg font-bold leading-tight tabular-nums">
                        {main}
                      </span>
                    </dd>
                    {hint ? (
                      <dd className="mt-0.5 text-xs leading-tight text-muted">{t(hint)}</dd>
                    ) : null}
                    {scales ? <PowerElevenHint main={main} /> : null}
                  </div>
                );
              })}
          </dl>

          {/*
            Charging the Super, which the game never tells you and no other site
            publishes. The wiki gives a percentage per hit; the useful form is
            the count, so that is what leads.

            `shotsToSuper` is null wherever the rate is conditional — Piper
            charges "8.225-41.225%" depending on range — and the row is dropped
            rather than reduced to an average that would be wrong at both ends.
          */}
          {wiki.stats.shotsToSuper ||
          wiki.stats.attackSuperCharge ||
          wiki.stats.hyperchargeMultiplier ? (
            <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-3">
              {wiki.stats.shotsToSuper ? (
                <div className="card p-3">
                  <dt className="label-game text-xs leading-tight text-muted">{t('Hits to Super')}</dt>
                  <dd className="mt-1.5 text-lg font-bold leading-tight tabular-nums">
                    {wiki.stats.shotsToSuper}
                  </dd>
                  <dd className="mt-0.5 text-xs leading-tight text-muted">{t('from empty, all hits landing')}</dd>
                </div>
              ) : null}

              {wiki.stats.attackSuperCharge ? (
                <div className="card p-3">
                  <dt className="label-game text-xs leading-tight text-muted">{t('Super charge')}</dt>
                  <dd className="mt-1.5 text-lg font-bold leading-tight tabular-nums">
                    {wiki.stats.attackSuperCharge}
                  </dd>
                  <dd className="mt-0.5 text-xs leading-tight text-muted">{t('per hit')}{wiki.stats.attackBullets
                      ? t(' · {attackBullets} per attack', { attackBullets: wiki.stats.attackBullets })
                      : ''}
                  </dd>
                </div>
              ) : null}

              {wiki.stats.hyperchargeMultiplier ? (
                <div className="card p-3">
                  <dt className="label-game text-xs leading-tight text-muted">{t('Hypercharge boost')}</dt>
                  <dd className="mt-1.5 flex items-center gap-2">
                    {hyperchargeArt ? (
                      <Image src={hyperchargeArt} alt="" width={28} height={28} className="size-7 shrink-0 object-contain" unoptimized />
                    ) : (
                      <HyperchargeIcon className="size-5 shrink-0" />
                    )}
                    <span className="text-lg font-bold leading-tight tabular-nums">
                      {wiki.stats.hyperchargeMultiplier}
                    </span>
                  </dd>
                  <dd className="mt-0.5 text-xs leading-tight text-muted">{t('speed, damage and shield')}</dd>
                </div>
              ) : null}
            </dl>
          ) : null}
        </section>
      ) : null}

      {/*
        Abilities, upgrades and what owners buy, together and directly after
        the combat stats.
        
        Performance used to come first, which put three win-rate tables between
        a reader and the answer to "what do I build on this". Somebody who has
        just unlocked a brawler wants the kit; the win rates are for deciding
        whether to unlock it at all, and that reader scrolls.
      */}
      <div id="build" className="scroll-mt-24" />
      <BuildAndUpgrades
        name={name}
        brawler={brawler}
        starPowers={starPowers}
        gadgets={gadgets}
        gears={gears}
        gearNames={gearNames}
        gearText={gearText}
        hyperCharges={hyperCharges}
        hyperchargeName={wiki?.hypercharge?.name ?? null}
        hyperchargeDescription={wiki?.hypercharge?.description ?? null}
        buffieEffects={buffieEffects}
        buffies={buffies}
        build={build}
        abilityChoices={abilityChoices}
        wiki={wiki}
      />

      {/* The same build inside the game, from the bubble (2026-12-02). */}
      <BubbleAppStrip from="brawler" />

      {/* Site ad (2026-12-03): mid-page, between the build and the numbers. */}
      <AdsterraNative unit="nativeMid" />

      <section>
        <SectionHeading title={t('Performance')} />
        {/* The headline numbers moved into the hero (2026-11-11); the trend stays here. */}
        {stat ? null : (
          /* An empty state that ends the visit is a wasted one. This says what
             is missing and offers the two pages that do have an answer. */
          <div className="card p-6">
            <p className="text-sm leading-relaxed text-muted">{t('Not enough battles for {name} yet. New brawlers fill in within a few days.', { name: name })}</p>
            <div className="mt-4 flex flex-wrap gap-2">
              <Link
                href={lp('/tier-list/ranked')}
                className="rounded-lg border border-border px-3 py-1.5 text-sm font-medium text-muted transition-colors hover:border-brand/50 hover:text-foreground"
              >{t('Ranked tier list')}</Link>
              <Link
                href={lp('/brawlers')}
                className="rounded-lg border border-border px-3 py-1.5 text-sm font-medium text-muted transition-colors hover:border-brand/50 hover:text-foreground"
              >{t('Browse all brawlers')}</Link>
            </div>
          </div>
        )}

        {trend.length > 0 ? (
          <div className="mt-3">
            <BrawlerTrend points={trend} accent={accent} events={balanceEvents} />
          </div>
        ) : null}
      </section>

      {splits.modes.length > 0 || splits.maps.length > 0 ? (
        <section id="maps" className="scroll-mt-24">
          <SectionHeading
            title={t('Where it performs')}
            subtitle={t('Each mode and map is compared with its own average.')}
          />
          <BrawlerSplits
            modes={splits.modes}
            maps={splits.maps}
            modeIconFor={(mode) => modeMeta.get(mode.toLowerCase())?.imageUrl ?? null}
            mapImageFor={(split) =>
              activeMaps.find((m) => m.mapSlug === slugify(split.mapName ?? '') && m.scHash === split.mode)?.map.imageUrl ?? null
            }
            mapSlugFor={(split) => {
              const match = activeMaps.find(
                (m) => m.mapSlug === slugify(split.mapName ?? '') && m.scHash === split.mode,
              );
              return match ? `/maps/${match.modeSlug}/${match.mapSlug}` : null;
            }}
          />
        </section>
      ) : null}

      {pairings ? (
        <section id="matchups" className="scroll-mt-24">
          <SectionHeading
            title={t('Matchups')}
            subtitle={t('Which brawlers {v} beats, which ones win the matchup, and who to draft alongside.', { v: name.toLowerCase() })}
          />
          <BrawlerMatchups
            pairings={pairings}
            brawlerId={brawlerId}
            brawlerName={brawler.name}
            brawlerMeta={brawlerMeta}
            indexablePairs={indexablePairs}
          />
          <Link
            href={lp(`/brawlers/${resolved.slug}/counters`)}
            className="mt-3 inline-flex text-sm font-semibold text-brand hover:underline"
          >{t('How to counter {name} in Ranked, by rank →', { name: name })}</Link>
        </section>
      ) : null}

      <section id="players" className="scroll-mt-24">
        <SectionHeading title={t('Top players with {v}', { v: brawler.name.toLowerCase() })} />
        <Suspense fallback={<TableSkeleton rows={5} />}>
          <BrawlerLeaderboard brawlerId={brawlerId} />
        </Suspense>
      </section>

      {skins.length > 0 ? (
        <section id="skins" className="scroll-mt-24">
          <SectionHeading
            title={t('Skins')}
            subtitle={t('Which {name} skins players actually equip, from the sampled snapshot pool.', { name: name })}
          />
          <BrawlerSkins
            skins={skins}
            portrait={brawlerMeta.get(brawler.id)?.imageUrl ?? brawler.imageUrl}
            brawlerName={brawler.name}
            artFor={(skin) => fankitSkin(brawler.id, brawler.name, skin.name)}
          />
        </section>
      ) : null}

      {wiki && wiki.history.length > 0 ? (
        <section>
          <SectionHeading
            title={t('Balance history')}
            subtitle={t('The last changes Supercell made to {name}. Cosmetic releases are left out.', { name: name })}
            aside={`${wiki.history.length} recorded`}
          />
          <ol className="card divide-y divide-border overflow-hidden">
            {wiki.history.slice(0, BALANCE_CHANGES_SHOWN).map((change, index) => (
              <li
                key={`${change.date}-${index}`}
                className="flex flex-wrap items-baseline gap-x-3 gap-y-1 px-4 py-3"
              >
                <span className="w-20 shrink-0 text-xs tabular-nums text-muted">{change.date}</span>
                <span
                  className={`label-game shrink-0 rounded-md px-1.5 py-0.5 text-xs ${
                    change.kind === 'Buff'
                      ? 'bg-victory/15 text-victory'
                      : change.kind === 'Nerf'
                        ? 'bg-defeat/15 text-defeat'
                        : 'bg-surface-2 text-muted'
                  }`}
                >
                  {change.kind}
                </span>
                <span className="min-w-0 flex-1 text-sm leading-relaxed">{t(change.text)}</span>
              </li>
            ))}
          </ol>
        </section>
      ) : null}

      {wiki ? (
        /* Attribution, once, for everything on this page that came from the
           wiki: the combat stats, the resolved ability text, the hypercharge
           effect and the buffie effects. Their text is CC-BY-SA. */
        <p className="text-xs leading-relaxed text-muted">{t('Combat stats, ability and gear descriptions, hypercharge and buffie effects, and balance history from the')}{' '}
          <a
            href={lp(wikiPageUrl(wiki.title))}
            rel="noreferrer noopener"
            target="_blank"
            className="font-medium text-brand hover:underline"
          >{t('Brawl Stars Wiki')}</a>{t(', CC-BY-SA. Win rates, pick rates and matchups are our own.')}</p>
      ) : null}

      <section>
        <SectionHeading title={t('{name} FAQ', { name: name })} />
        <dl className="card divide-y divide-border">
          {faq.map((item) => (
            <div key={item.question} className="p-4">
              <dt className="font-semibold">{t(item.question)}</dt>
              <dd className="mt-1 text-sm leading-relaxed text-muted">{t(item.answer)}</dd>
            </div>
          ))}
        </dl>
      </section>
    </div>
  );
}

/**
 * The artwork source occasionally lists an accessory under the wrong brawler
 * (Bolt carries two of Brock's gadgets), so membership is taken from the
 * official catalogue and the artwork source only supplies the art. Falls back
 * to the artwork source when the official entry is missing, which is the case
 * for limited-time brawlers it never lists.
 */
function ownedBy(items: BAAccessory[], official: BSAccessory[] | undefined): BAAccessory[] {
  if (!official?.length) return items;
  const allowed = new Set(official.map((a) => a.id));
  return items.filter((item) => allowed.has(item.id));
}

/**
 * Splits a wiki stat into a headline number and its qualifier.
 *
 * The infobox writes these as one string — "0.7 seconds (Very Fast)",
 * "7.67 (Long)" — which at heading size in a six-across grid truncated to
 * something unreadable on every card. The parenthetical is the part that can
 * wrap to a second line, and "seconds" shortens to "s" so the number itself
 * always fits.
 */
function splitStat(value: string): { main: string; hint: string | null } {
  const match = /^(.*?)\s*\((.+)\)\s*$/.exec(value);
  const main = (match ? match[1] : value).replace(/\s*seconds?$/i, 's');
  return { main: main.trim() || value, hint: match ? match[2].trim() : null };
}

/** ["A", "B", "C"] -> "A, B and C". Returns "none yet" for an empty list. */
function listOf(items: string[]): string {
  if (items.length === 0) return 'none yet';
  if (items.length === 1) return items[0];
  return `${items.slice(0, -1).join(', ')} and ${items[items.length - 1]}`;
}

/**
 * The Power 11 figure for a stat that scales with Power Level.
 *
 * Health and damage rise 10% of base per level — raised from 5% in the
 * 23/10/24 balance change, which Piper's own history records — so Power 11 is
 * ten levels above Power 1 and therefore exactly double.
 *
 * Renders nothing unless the wiki gave a clean number. Infobox values carry
 * qualifiers and alternates ("720 (Normal)<br>864 (with Hypercharge)"), and a
 * doubled *guess* at one of those would repeat the mistake this replaced: a
 * confident figure that happens to be wrong. Silence is the honest fallback.
 */
function PowerElevenHint({ main }: { main: string }) {
  const t = getT(requestLocale());
  const cleaned = main.replace(/,/g, '').trim();
  if (!/^\d+(\.\d+)?$/.test(cleaned)) return null;

  const doubled = Number(cleaned) * 2;
  if (!Number.isFinite(doubled) || doubled === 0) return null;

  return (
    <dd className="mt-0.5 text-xs font-semibold leading-tight text-brand tabular-nums">{t('{v} at Power 11', { v: doubled.toLocaleString('en-US') })}</dd>
  );
}
