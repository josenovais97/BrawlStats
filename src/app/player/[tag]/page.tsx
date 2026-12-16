import { Suspense } from 'react';
import type { Metadata } from 'next';
import { headers } from 'next/headers';
import { after } from 'next/server';

import { BattleLog } from '@/components/player/battle-log';
import { LastOnline } from '@/components/player/last-online';
import { PlayerBrawlers } from '@/components/player/player-brawlers';
import { PlayerBrawlersWithArt } from '@/components/player/player-brawlers-art';
import { PlayerHeader } from '@/components/player/player-header';
import { PlayerLevels } from '@/components/player/player-levels';
import { PlayerProgress } from '@/components/player/player-progress';
import { BattleAutopsySection } from '@/components/player/battle-autopsy-section';
import { PlayerPatchImpact } from '@/components/player/player-patch-impact';
import { PlayerPushNow } from '@/components/player/player-push-now';
import { PlayerRosterPlan } from '@/components/player/player-roster-plan';
import { PlayerVerdict } from '@/components/player/player-verdict';
import { SinceLastVisit } from '@/components/player/since-last-visit';
import { PlayerMetaFit } from '@/components/player/player-meta-fit';
import { PlayerRankedPicks } from '@/components/player/player-ranked-picks';
import { PlayerRecords, PlayerStats } from '@/components/player/player-stats';
import { PlayerSkillScore } from '@/components/player/player-skill-score';
import { PlayerShowcase } from '@/components/player/player-showcase';
import { PlayerUpgradeGap } from '@/components/player/player-upgrade-gap';
import { ErrorState } from '@/components/ui/error-state';
import { BattleLogSkeleton, InsightsSkeleton } from '@/components/ui/skeletons';
import { SectionHeading } from '@/components/ui/section-heading';
import { PlayerProgression } from '@/components/player/player-progression';
import { MetaRadar } from '@/components/meta/meta-radar';
import { Panel } from '@/components/ui/panel';
import { ProfileGroup } from '@/components/player/profile-group';
import { ProfileTabs } from '@/components/player/profile-tabs';
import { PlayerValueTeaser } from '@/components/player/player-value-teaser';
import { RecentSearchRecorder } from '@/components/recent-search-recorder';
import { RosterRecorder } from '@/components/player/roster-recorder';
import { ensureSlug, supporterProfile } from '@/lib/bubble-supporter';
import { kudosTotals } from '@/lib/profile-kudos';
import { recordProfileView } from '@/lib/profile-views';
import { PlayerInsights } from '@/components/player/player-insights';
import { PlayerPlacements } from '@/components/player/player-placements';
import { PlayerRanked } from '@/components/player/player-ranked';
import { PlayerSeason, SeasonTeaser } from '@/components/player/player-season';
import { PlayerActivity } from '@/components/player/player-activity';
import { PlayerPlaystyle } from '@/components/player/player-playstyle';
import { BattleMomentum } from '@/components/player/battle-momentum';
import { PlayerTrophies } from '@/components/player/player-trophies';
import {
  getEventRotation,
  getOfficialBrawlers,
  getPlayer,
  getPlayerRankings,
} from '@/lib/bs-api';
import { getGameModeMap, modeLabel } from '@/lib/brawlapi';
import type { BAGameMode } from '@/types/brawlapi';
import { coinsToMaxFrom, computeProgression, estimatePlaytime } from '@/lib/progression';
import { patchImpact, patchIsRecent, type PatchImpact } from '@/lib/patch-impact';
import { pushOptions } from '@/lib/push-now';
import { getHiddenMeta } from '@/lib/hidden-meta';
import { rosterPlan } from '@/lib/roster-optimizer';
import { changesFromNotes, getLatestReleaseNotes } from '@/lib/release-notes';
import { computeSkillScore } from '@/lib/skill-score';
import { toApiError } from '@/lib/errors';
import {
  getLadderMapForm,
  getPatchSplit,
  getMetaIndex,
  getBestPicksByMode,
  getRankedMapPicks,
  getPlayerBrawlerPlacements,
  getReleasedBuffieCount,
  getTrophyHistory,
  getRankedPercentile,
  getTrophyPercentile,
  recordLookup,
} from '@/lib/stats';
import { displayTag, normalizeTag } from '@/lib/tags';
import type { BSPlayer } from '@/types/brawlstars';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { getT } from '@/lib/t';
import { requestLocale } from '@/lib/request-locale';
import { SupportLine } from '@/components/support/support-line';
import { YoutubeCard } from '@/components/youtube-card';

interface PageProps {
  params: Promise<{ tag: string }>;
}

export async function generateMetadata({ params }: PageProps): Promise<Metadata> {
  const t = getT(requestLocale());
  const { tag } = await params;
  try {
    const player = await getPlayer(tag);
    return {
      title: `${player.name} (${displayTag(player.tag)})`,
      description: t('{name} has {v} trophies and {length} brawlers.', { name: player.name, v: player.trophies.toLocaleString('en-US'), length: player.brawlers.length }),
      // Normalised, so #ABC, %23ABC and abc all resolve to one indexable URL
      // rather than three competing ones.
      alternates: { canonical: `/player/${normalizeTag(player.tag)}` },
      /*
       * 2026-10-29: none indexed any more. AdSense rejected the site as "low
       * value content", and a hundred profiles of API data with no search
       * visits in 90 days were the clearest example. The allowlist still opens
       * them to crawlers in robots.txt, so Google can read this and drop them.
       */
      robots: { index: false, follow: true },
    };
  } catch {
    // A failed lookup renders "Player not found" (or an API error) with a 200,
    // and an allowlisted tag sits in the sitemap: a banned top player left
    // one such page there for Google to index (2026-10-27). Never index it.
    return { title: t('Player {tag}', { tag: displayTag(tag) }), robots: { index: false, follow: true } };
  }
}

export default async function PlayerPage({ params }: PageProps) {
  const t = getT(requestLocale());
  const { tag } = await params;

  let player;
  try {
    player = await getPlayer(tag);
  } catch (err) {
    const apiError = toApiError(err);
    return (
      <ErrorState
        code={apiError.code}
        title={apiError.code === 'notFound' ? t('Player not found') : undefined}
        detail={
          apiError.code === 'notFound'
            ? t('No player exists with the tag {tag}. Check it in-game under your profile.', { tag: displayTag(tag) })
            : undefined
        }
      />
    );
  }

  /*
   * Every successful lookup widens the sampling pool the tier list draws on —
   * but only a lookup somebody actually asked for.
   *
   * `<Link>` prefetches, and a prefetch renders this page on the server exactly
   * like a visit. The leaderboard lists a hundred players, so one visitor
   * scrolling it quietly enrolled a hundred accounts into the sampling pool,
   * each costing ~110 KB a day in brawler snapshots and two API calls per run.
   * Measured on 2026-08-21: scrolling `/leaderboard` once fires 101 of them.
   *
   * A prefetch is a guess that someone might click, not a visit, and Next says
   * which is which in the request headers. Reading them here is the rule in one
   * place; `prefetch={false}` on the big lists is the same rule enforced early,
   * where it also saves the render.
   *
   * `after` runs it once the response is sent, so it never delays the page.
   */
  const requestHeaders = await headers();
  const isPrefetch = requestHeaders.get('next-router-prefetch') === '1';

  if (!isPrefetch) {
    // "Profile views this week" in the Bubble app (lib/profile-views).
    const viewer =
      requestHeaders.get('cf-connecting-ip') ?? requestHeaders.get('x-forwarded-for')?.split(',')[0]?.trim() ?? 'unknown';
    const userAgent = requestHeaders.get('user-agent');
    after(() => recordProfileView(normalizeTag(player.tag), viewer, userAgent));
    after(() =>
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
        // Ids and power levels only. The evolution point needs roster depth
        // and meta coverage, and both are derived in one place inside
        // recordLookup so two callers cannot compute them differently.
        roster: player.brawlers.map((b) => ({ id: b.id, power: b.power })),
      }),
    );
  }

  // Artwork metadata is a separate, keyless source. If it is unavailable the
  // page still renders — brawler cards just fall back to CDN-pattern URLs.
  // The official catalogue supplies the per-brawler totals that progression
  // needs (gears and hypercharges are not in the brawlapi payload).
  const normalizedTag = normalizeTag(player.tag);

  const [brawlerMeta, catalogue] = await Promise.all([
    getBrawlerArtMap().catch(() => new Map()),
    getOfficialBrawlers()
      .then((r) => r.items)
      .catch(() => []),
  ]);

  // Database reads run one at a time so the page never needs more than one
  // connection, and each degrades to null/empty on its own.
  const placements = await getPlayerBrawlerPlacements(normalizedTag);
  const standing = await getTrophyPercentile(player.trophies);
  // Only for an account that has actually played Ranked this season: a
  // percentile for an unranked player would rank them against a ladder they
  // are not on.
  const rankedStanding = player.rankedElo
    ? await getRankedPercentile(player.rankedElo).catch(() => null)
    : null;
  const releasedBuffies = await getReleasedBuffieCount();
  const trophyHistory = await getTrophyHistory(normalizedTag);
  // Bubble Supporter: the gold frame, badge, cover and status on the header (2026-12-02).
  const supporter = await supporterProfile(normalizedTag).catch(() => null);
  // The short link is made from the name the first time the gold profile is seen without one.
  if (supporter && !supporter.slug) after(() => ensureSlug(normalizedTag, player.name).catch(() => null));
  // Kudos visitors gave the gold profile (lib/profile-kudos).
  const kudos = supporter ? await kudosTotals(normalizedTag).catch(() => null) : null;
  // The trophy tier list, joined against this roster below and onto every tile
  // in the grid. Empty without a database, which every consumer handles.
  const metaIndex = await getMetaIndex('trophy', 7);
  /*
   * The live Ranked rotation, for `PlayerRankedPicks`. A cached read shared by
   * every profile view, so this costs one query per revalidation window rather
   * than one per visitor.
   */
  const rankedMaps = await getRankedMapPicks(3).catch(() => []);
  /*
   * Picks are read per mode rather than per map: people choose a brawler for
   * Gem Grab, not for Hard Rock Mine specifically. The rotation still decides
   * *which* modes are shown, so this stays scoped to what is queueable now.
   */
  const rotationModes = [...new Set(rankedMaps.map((m) => m.mode))];
  const [picksByMode, modeMeta, rotation, mapForm, hidden] = await Promise.all([
    /*
     * Deep enough that a mode almost always has an answer this account can
     * actually play. At five, a roster missing the top handful produced four
     * cards in a row reading "one upgrade away" and nothing to press.
     */
    getBestPicksByMode(15).catch(() => new Map()),
    getGameModeMap().catch(() => new Map<string, BAGameMode>()),
    /*
     * The live rotation and per-map ladder form, for `PlayerPushNow`. Both are
     * cached reads shared by every profile, so the section costs the same
     * whether one person opens a profile or a thousand do.
     */
    getEventRotation().catch(() => []),
    getLadderMapForm().catch(() => new Map()),
    /*
     * The ranked meta as a whole, for the radar. A cached read shared with
     * /hidden-meta and every other profile, so plotting eighty-five brawlers
     * here costs one query per revalidation window rather than one per
     * visitor — and the chart cannot disagree with that page, because it is
     * the same numbers and the same percentile cuts.
     */
    getHiddenMeta().catch(() => null),
  ]);

  const push = pushOptions({ rotation, brawlers: player.brawlers, form: mapForm });

  /*
   * Uses exactly the inputs `PlayerRankedPicks` already has, so the plan and
   * the mode cards below it can never disagree about what "covered" means.
   */
  const plan = rosterPlan({
    brawlers: player.brawlers,
    picksByMode,
    modes: rotationModes,
    modeLabels: new Map(rotationModes.map((mode) => [mode, modeLabel(modeMeta, mode)])),
  });

  /*
   * Only while the update is recent. This is the one section on the profile
   * with a natural expiry: "what did the patch do to me" is urgent for a couple
   * of weeks and then becomes another permanent block on a long page, so it
   * removes itself rather than accumulating.
   */
  const notes = await getLatestReleaseNotes().catch(() => null);

  let impact: PatchImpact | null = null;
  if (notes?.publishedAt && patchIsRecent(notes.publishedAt) && catalogue.length > 0) {
    const changes = changesFromNotes(
      notes,
      catalogue.map((b: { name: string }) => b.name),
    );
    const split = await getPatchSplit(notes.publishedAt.slice(0, 10)).catch(
      () => new Map(),
    );
    impact = patchImpact({
      changes,
      brawlers: player.brawlers,
      split,
      byName: new Map(
        catalogue.map((b: { id: number; name: string }) => [b.name.toLowerCase(), b.id]),
      ),
    });
  }

  const progression = computeProgression(player, catalogue, releasedBuffies);
  const playtime = estimatePlaytime(player);
  // Pure function over the payload we already have — no database, no extra
  // call. The catalogue length is passed so roster-completeness scales as
  // Supercell adds brawlers instead of being pinned to today's count.
  const skill = computeSkillScore(player, catalogue.length || undefined);

  const tileMeta = Object.fromEntries(
            [...brawlerMeta.entries()].map(([id, b]) => [
              id,
              {
                imageUrl: b.imageUrl,
                rarityColor: b.rarity.color,
                rarityName: b.rarity.name,
                // `tier` is undefined below the sample floor, which the tile
                // renders as no chip rather than as a bottom-tier one.
                tier: metaIndex.get(id)?.tier ?? undefined,
                metaScore: metaIndex.get(id)?.metaScore ?? undefined,
              },
            ]),
          );

  return (
    <div className="space-y-8">
      <RecentSearchRecorder
        kind="player"
        tag={normalizedTag}
        name={player.name}
        icon={player.icon?.id}
      />
      {/* Remembers the roster on this device so the draft helper can offer to
          recommend only from brawlers this account owns. Nothing leaves the
          browser — see `lib/roster`. */}
      <RosterRecorder
        tag={normalizedTag}
        name={player.name}
        owned={player.brawlers.map((b) => b.id)}
        power11={player.brawlers.filter((b) => b.power >= 11).map((b) => b.id)}
      />
      <PlayerHeader
        player={player}
        supporter={supporter}
        kudos={kudos}
        lastOnline={
          <Suspense fallback={null}>
            <LastOnline tag={tag} />
          </Suspense>
        }
      />
      {/* High in the page on purpose: a returning visitor's first question is
          "what changed", and it costs nothing to answer. Every number here is
          already on screen below. */}
      <SinceLastVisit
        tag={normalizedTag}
        trophies={player.trophies}
        brawlers={player.brawlers.length}
        power11={player.brawlers.filter((b) => b.power >= 11).length}
        hyperCharges={player.brawlers.reduce(
          (sum, b) => sum + (b.hyperCharges?.length ?? 0),
          0,
        )}
        skill={skill.score}
      />
      <Suspense fallback={<div className="skeleton h-[6.5rem] rounded-2xl" />}>
        <PlayerValueTeaser player={player} tag={normalizedTag} />
      </Suspense>
      <ProfileTabs
        tabs={[
        {
          id: 'overview',
          label: t('Overview'),
          content: (
            <ProfileGroup title={t('Overview')}>
        {/*
         * The signature element first and on its own, then the game's own
         * verdict underneath it.
         *
         * These were a two-column row, which looked balanced and was not: the
         * skill score is taller than three tiers and two standings, so `h-full`
         * stretched Ranking to match and left four hundred pixels of floor
         * under it. Worse, side by side and identically bordered they read as
         * two equal readouts -- and they are not. One is what this site makes
         * of the account and is the reason to be on this page rather than in
         * the game; the other is what the game already told you.
         */}
        <PlayerSkillScore skill={skill} />

        <Suspense
          fallback={
            <PlayerRanked player={player} standing={standing} rankedStanding={rankedStanding} />
          }
        >
          <RankedWithBoard
            player={player}
            standing={standing}
            rankedStanding={rankedStanding}
            tag={normalizedTag}
          />
        </Suspense>

        {/* The Ranked tab's season, one tap away (2026-11-10). */}
        {player.rankedElo || player.highestAllTimeRankedElo ? (
          <Suspense fallback={null}>
            <SeasonTeaser player={player} tag={normalizedTag} brawlerMeta={brawlerMeta} />
          </Suspense>
        ) : null}

        {/* The Bubble app's brawler levels, to look at and share (2026-12-16). */}
        {player.rankedElo || player.highestAllTimeRankedElo ? (
          <Suspense fallback={null}>
            <PlayerLevels player={player} tag={normalizedTag} brawlerMeta={brawlerMeta} shining={Boolean(supporter)} />
          </Suspense>
        ) : null}

        {/* How this account plays: main, classes, modes (2026-11-11). */}
        <Suspense fallback={null}>
          <PlayerPlaystyle player={player} tag={normalizedTag} brawlerMeta={brawlerMeta} modeMeta={modeMeta} />
        </Suspense>

        {/*
          The account's own brawlers, drawn in the skins actually equipped,
          with what is on a streak and what is nearly at its next prestige.
          After the two judgements above and before the battle-log detail:
          it is the part of Overview that is about *this* player's roster
          rather than a number about it.

          Streamed: the skin art is one cached wiki sweep, and on the first
          view of a day that sweep must never hold the profile up. The
          fallback holds roughly the panel's height so nothing below jumps.
        */}
        <Suspense fallback={<div className="skeleton h-[30rem] rounded-2xl" />}>
          <PlayerShowcase brawlers={player.brawlers} brawlerMeta={brawlerMeta} />
        </Suspense>

        {/*
          How the account is actually doing lately, which belongs on the tab
          somebody lands on rather than two tabs away under the battle log.
          It is also what keeps Overview from being thin: the readiness
          verdict below renders nothing on an account with nothing left to
          upgrade, and on those profiles this tab was two panels and a lot of
          floor.
        */}
        <Suspense fallback={<InsightsSkeleton />}>
          <PlayerInsights tag={tag} playerTag={player.tag} brawlerMeta={brawlerMeta} />
        </Suspense>

        {/* Full width underneath, because it is a per-mode readout that wants
            the room and is the conclusion the two above lead to. */}
        {plan ? (
          <PlayerVerdict
            plan={plan}
            usable={player.brawlers.filter((b) => b.power >= 9).length}
            total={player.brawlers.length}
          />
        ) : null}            </ProfileGroup>
          ),
        },
        /*
         * The Bubble app's Season Wrapped as a tab (2026-11-10): Ranked games
         * only. Second, because it is the tab people share. Left out for an
         * account that has never played Ranked rather than shown empty.
         * Streamed: its reads must never hold up the tab people land on.
         */
        ...(player.rankedElo || player.highestAllTimeRankedElo
          ? [
              {
                id: 'ranked',
                label: t('Ranked'),
                content: (
                  <ProfileGroup title={t('Ranked')}>
                    <Suspense fallback={<div className="skeleton h-[34rem] rounded-2xl" />}>
                      <PlayerSeason
                        player={player}
                        tag={normalizedTag}
                        brawlerMeta={brawlerMeta}
                        modeMeta={modeMeta}
                        averageRate={
                          new Map(
                            (hidden?.points ?? [])
                              .filter((p) => p.winRate !== null)
                              .map((p) => [p.brawlerId, p.winRate as number]),
                          )
                        }
                      />
                    </Suspense>
                  </ProfileGroup>
                ),
              },
            ]
          : []),
        /* The trophy road's version of the Ranked tab (2026-11-11). */
        {
          id: 'trophies',
          label: t('Trophies'),
          content: (
            <ProfileGroup title={t('Trophies')}>
              <Suspense fallback={<div className="skeleton h-[34rem] rounded-2xl" />}>
                <PlayerTrophies player={player} tag={normalizedTag} brawlerMeta={brawlerMeta} modeMeta={modeMeta} />
              </Suspense>
            </ProfileGroup>
          ),
        },
        {
          id: 'account',
          label: t('Account'),
          content: (
            <ProfileGroup title={t('The account')}>
        <PlayerStats player={player} />
        {/* Streamed for the skin art; the fallback holds the hero row's
            height so the panels below do not jump when it lands. */}
        <Suspense fallback={<div className="skeleton h-[13rem] rounded-2xl" />}>
          <PlayerRecords player={player} brawlerMeta={brawlerMeta} />
        </Suspense>
        {/* Only ever populated for the couple of hundred players holding a
            global brawler placement, so it sits with the other reference
            readouts rather than above them. */}
        <PlayerPlacements
          placements={placements}
          iconFor={(id) => brawlerMeta.get(id)?.imageUrl}
        />
        {/*
          Not paired, and the attempt is worth recording. These two were set
          side by side on the theory that both are about progress -- but one is
          three figures and a caveat and the other is eight bars, five
          investment tiles and a note. `h-full` duly stretched the short one to
          match the tall one and left half a panel of nothing, which looked far
          worse than the stacking it was meant to fix.
          
          Two panels only belong in a row when they carry comparable weight.
          Skill score and Ranking do; these do not.
        */}
        <PlayerProgress points={trophyHistory} />
        <PlayerProgression progression={progression} playtime={playtime} />
            </ProfileGroup>
          ),
        },
        {
          id: 'next',
          label: t('Do next'),
          content: (
            <ProfileGroup title={t('What to do next')}>
        {/* Streamed for the skin art and map list; the fallback holds the
            card's height so the picks below do not jump. */}
        <Suspense fallback={<div className="skeleton h-[16rem] rounded-2xl" />}>
          <PlayerPushNow
            options={push}
            brawlers={player.brawlers}
            brawlerMeta={brawlerMeta}
            modeMeta={modeMeta}
          />
        </Suspense>

        {/* After the rotation, because it narrows the same question to the maps
            that are actually queueable right now. */}
        <PlayerRankedPicks
          brawlers={player.brawlers}
          picksByMode={picksByMode}
          modes={rotationModes}
          brawlerMeta={brawlerMeta}
          modeMeta={modeMeta}
        />

        {impact && notes?.publishedAt ? (
          <PlayerPatchImpact
            impact={impact}
            patch={{ title: notes.title, url: notes.url, date: notes.publishedAt }}
            brawlerMeta={brawlerMeta}
          />
        ) : null}

        {plan ? <PlayerRosterPlan plan={plan} brawlerMeta={brawlerMeta} /> : null}

        {/* Beside the upgrade plan rather than after Progression, which is
            where it used to sit. Both of these say "spend your coins here" and
            they are the only two sections that do; the coins figure that used
            to justify the old placement is one group away, while the plan it
            belongs beside was three. Renders nothing on a maxed account rather
            than carrying an empty prompt. */}
        <PlayerUpgradeGap
          brawlers={player.brawlers}
          brawlerMeta={brawlerMeta}
          coinsPerLevel={coinsToMaxFrom}
        />            </ProfileGroup>
          ),
        },
        {
          id: 'battles',
          label: t('Battles'),
          content: (
            <ProfileGroup title={t('Battles')}>
        {/* The month first (2026-11-10): every mode, for accounts the
            sampler visits; renders nothing for the rest. */}
        <Suspense fallback={null}>
          <PlayerActivity tag={normalizedTag} brawlerMeta={brawlerMeta} />
        </Suspense>

        {/* The last 25 games as a trophy line (2026-11-11). */}
        <Suspense fallback={null}>
          <BattleMomentum tag={tag} />
        </Suspense>

        {/* Above the log rather than below it: this is the same subject read one
            level up, and the reader should meet the conclusion before scrolling
            twenty-five rows of evidence. */}
        <Suspense fallback={null}>
          <BattleAutopsySection
            tag={tag}
            player={player}
            brawlerMeta={brawlerMeta}
            modeMeta={modeMeta}
          />
        </Suspense>

        <section>
          <SectionHeading title={t('Recent battles')} />
          <Suspense fallback={<BattleLogSkeleton />}>
            <BattleLog
              tag={tag}
              playerTag={player.tag}
              brawlerMeta={brawlerMeta}
              modeMeta={modeMeta}
              brawlers={player.brawlers}
            />
          </Suspense>
        </section>            </ProfileGroup>
          ),
        },
        {
          id: 'brawlers',
          label: t('Brawlers'),
          content: (
            <ProfileGroup title={t('Brawlers')} subtitle={t('{length} unlocked, read against the current tier list.', { length: player.brawlers.length })}>
        {/*
          The whole ranked meta, with this roster lit up on it.

          The list underneath says which top-tier brawlers are owned; this
          says what that looks like. Every brawler is drawn whether owned or
          not, because the holes are the finding — a dark patch in the
          top-right corner is precisely the thing worth seeing, and leaving out
          what the account does not have would delete it.

          Same component, same percentile cuts and same data as /hidden-meta,
          so the two cannot disagree about who is in which corner.
        */}
        {hidden ? (
          <Panel
            title={t('Your roster on the meta')}
            aside={`${hidden.rated} brawlers rated`}
          >
            <MetaRadar
              bare
              points={hidden.points}
              cuts={hidden.cuts}
              windowDays={hidden.windowDays}
              owned={new Set(player.brawlers.filter((b) => b.power >= 9).map((b) => b.id))}
            />
          </Panel>
        ) : null}

        {/* Before the grid rather than three groups away from it. This is the
            roster judged against the meta and the grid is the roster itself,
            so the reading and the thing being read now sit together. */}
        <PlayerMetaFit
          brawlers={player.brawlers}
          meta={metaIndex}
          brawlerMeta={brawlerMeta}
        />

        {/* Portraits first, then the same grid in full-body skin art once the
            cached wiki sweep answers -- the tab never waits on it. */}
        <Suspense fallback={<PlayerBrawlers brawlers={player.brawlers} meta={tileMeta} />}>
          <PlayerBrawlersWithArt brawlers={player.brawlers} meta={tileMeta} tag={normalizedTag} />
        </Suspense>            </ProfileGroup>
          ),
        },
        ]}
      />

      <YoutubeCard />

      <SupportLine />
    </div>
  );
}

/**
 * The global top-200 board, streamed rather than blocking the page.
 *
 * It resolves to a rank for 200 players worldwide and to null for everyone
 * else, so awaiting it before first paint made every profile wait on an answer
 * that is almost always "not on the board". The fallback is the same section
 * without the rank, so nothing shifts when it arrives.
 */
async function RankedWithBoard({
  player,
  standing,
  rankedStanding,
  tag,
}: {
  player: BSPlayer;
  standing: Awaited<ReturnType<typeof getTrophyPercentile>>;
  rankedStanding: Awaited<ReturnType<typeof getRankedPercentile>>;
  tag: string;
}) {
  const globalRank = await getPlayerRankings('global', 200)
    .then((r) => r.items.find((p) => normalizeTag(p.tag) === tag)?.rank ?? null)
    .catch(() => null);

  return (
    <PlayerRanked
      player={player}
      globalRank={globalRank}
      standing={standing}
      rankedStanding={rankedStanding}
    />
  );
}
