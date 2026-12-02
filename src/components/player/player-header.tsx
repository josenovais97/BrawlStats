import Image from 'next/image';
import Link from 'next/link';

import { FavoriteButton } from '@/components/favorite-button';
import {
  BattlesIcon,
  ClubIcon,
  ExperienceIcon,
  PrestigeIcon,
  TrophyIcon,
} from '@/components/game-icons';
import { playerIconUrl, rankedLeagueIconUrl, rankedTierIconUrl } from '@/lib/brawlapi';
import { formatNumber, nameColorToCss, titleCaseLabel } from '@/lib/format';
import { ShareButton } from '@/components/player/share-button';
import { ShareImageButton } from '@/components/share-image-button';
import { normalizeTag } from '@/lib/tags';
import type { BSPlayer } from '@/types/brawlstars';
import { CLUB_LINK_REL } from '@/lib/link-rel';
import { getT } from '@/lib/t';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { type SupporterProfile, shortLink } from '@/lib/bubble-supporter';
import { fankitBody, fankitSkin } from '@/lib/fankit';
import { mains, skinLabel } from '@/lib/player-showcase';
import { ProfileKudos } from '@/components/player/profile-kudos';
import type { KudosTotals } from '@/lib/profile-kudos';
import { SUPPORTER_STATUSES } from '@/lib/supporter-status';
import { themeColors } from '@/lib/supporter-theme';

/** The supporter header's few twinkling stars: where, how big, and out of step. */
const SPARKS = [
  { left: '6%', top: '14%', size: 12, delay: '0s' },
  { left: '30%', top: '8%', size: 9, delay: '1.1s' },
  { left: '58%', top: '18%', size: 11, delay: '2.3s' },
  { left: '88%', top: '10%', size: 14, delay: '0.6s' },
  { left: '94%', top: '62%', size: 9, delay: '1.8s' },
];

export function PlayerHeader({
  player,
  lastOnline,
  supporter: supporterInfo = null,
  kudos = null,
}: {
  player: BSPlayer;
  /** Streamed in separately; derived from the battle log, not the player payload. */
  lastOnline?: React.ReactNode;
  /** The account's Bubble Supporter details (its app shows the badge), else null. */
  supporter?: SupporterProfile | null;
  /** A supporter's kudos so far (lib/profile-kudos). */
  kudos?: KudosTotals | null;
}) {
  const t = getT(requestLocale());
  /*
   * Bubble Supporter (2026-12-02, owner: "add like a nice border as well!
   * pump up supporters profiles!"): a gold frame turning slowly round the
   * header, a gold ring on the icon, and a badge under the name that leads to
   * the app's page. Only for tags whose app keeps "Show my Supporter badge"
   * on (lib/bubble-supporter).
   */
  const supporter = supporterInfo != null;
  const since = supporterInfo
    ? new Intl.DateTimeFormat(requestLocale(), { month: 'short', year: 'numeric', timeZone: 'UTC' }).format(supporterInfo.since)
    : null;
  /*
   * And two more (2026-12-02, owner): a cover across the top with the
   * account's main in the skin it wears, and the status line picked in the
   * app ("Looking for a duo"; lib/supporter-status). Fan Kit art only; no
   * art, no cover.
   */
  const main = supporter ? mains(player.brawlers, 1)[0] : undefined;
  // The cover: the brawler picked in the app if the account owns it, else the trophy main.
  const featured = (supporterInfo?.cover ? player.brawlers.find((b) => b.id === supporterInfo.cover) : undefined) ?? main;
  const skin = featured ? skinLabel(featured) : null;
  const coverArt = featured ? ((skin ? fankitSkin(featured.id, featured.name, skin) : null) ?? fankitBody(featured.id)) : null;
  // And the short link (brawlzone.net/u/woody), which Share hands out instead of the long one.
  const link = supporterInfo?.slug ? shortLink(supporterInfo.slug) : undefined;
  const status = supporterInfo?.status;
  const statusText = !status
    ? null
    : status === 'main'
      ? main
        ? t(SUPPORTER_STATUSES.main, { brawler: titleCaseLabel(main.name) })
        : null
      : t(SUPPORTER_STATUSES[status]);
  const lp = (path: string) => localePath(requestLocale(), path);
  const nameColor = nameColorToCss(player.nameColor);

  /*
   * The hero said who the account was and how many trophies it had, and
   * nothing at all about Ranked -- which on a competitive profile is half the
   * identity. A reader had to scroll past the tabs to find out that this
   * Silver I account peaked at Mythic I.
   *
   * Real tier art, with the league badge as the fallback the ranked section
   * already uses: `rankedRank` is the numbered tier and is absent on accounts
   * that only ever reached a league.
   */
  const rankedArt =
    rankedTierIconUrl(player.rankedRank) ?? rankedLeagueIconUrl(player.rankedRankName);
  const peakArt =
    rankedTierIconUrl(player.highestAllTimeRankedRank) ??
    rankedLeagueIconUrl(player.highestAllTimeRankedRankName);
  const hasRanked = Boolean(player.rankedRankName || player.highestAllTimeRankedRankName);
  /*
   * "Peak 174,081" under 174,081 reads like a second, different number until
   * the eye checks the digits. When they are the same, say what that means.
   */
  const atTrophyPeak = player.trophies >= player.highestTrophies;
  const atRankedPeak =
    Boolean(player.rankedRankName) &&
    player.rankedRankName?.trim().toUpperCase() ===
      player.highestAllTimeRankedRankName?.trim().toUpperCase();
  const shareTitle = `${player.name} on BrawlZone`;
  const shareText = `${player.name} (${player.tag}) has ${formatNumber(player.trophies)} trophies on BrawlZone`;

  return (
    <header
      className={`card card-glow relative overflow-hidden${supporter ? ' bz-supporter' : ''}`}
      style={supporterInfo ? themeStyle(supporterInfo) : undefined}
    >
      {/*
       * A wash tinted by the player's own name colour, so two profiles never
       * look identical and the header feels bespoke rather than templated.
       */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-x-0 top-0 h-40 opacity-[0.18]"
        style={{
          background: `radial-gradient(40rem 12rem at 18% 0%, ${nameColor}, transparent 70%)`,
        }}
      />
      {supporter ? (
        <>
          <div
            aria-hidden
            className="pointer-events-none absolute inset-0 opacity-30"
            style={{ background: 'radial-gradient(30rem 14rem at 100% 0%, var(--bz-a), transparent 70%)' }}
          />
          {SPARKS.map((k) => (
            <svg
              key={k.left}
              aria-hidden
              viewBox="0 0 24 24"
              className="bz-spark pointer-events-none absolute text-[var(--bz-hi)]"
              style={{ left: k.left, top: k.top, width: k.size, height: k.size, animationDelay: k.delay }}
            >
              <path fill="currentColor" d="M12 0c.6 6.2 5.8 11.4 12 12-6.2.6-11.4 5.8-12 12-.6-6.2-5.8-11.4-12-12C6.2 11.4 11.4 6.2 12 0Z" />
            </svg>
          ))}
        </>
      ) : null}

      {/*
       * Three rows that collapse into two from `sm` up, rather than three
       * columns that squeeze.
       *
       * The previous layout was a wrapping row whose middle column was
       * `flex-1 min-w-0`. That combination cannot wrap: a flex item allowed to
       * shrink to zero never overflows the line, so the browser kept all three
       * columns on one row and squeezed the middle to a sliver — while its own
       * contents (a 4xl heading, and chips that cannot shrink past their
       * padding) carried on at full size and spilled across the trophy card.
       * On a 360px phone that read as a broken page.
       *
       * So identity and trophies each get an explicit basis and are allowed to
       * wrap as whole blocks, and the chips are a full-width row of their own
       * at every width instead of being nested inside a shrinking column.
       */}
      {featured && coverArt ? (
        <div aria-hidden className="pointer-events-none relative h-24 overflow-hidden border-b border-[var(--bz-a)]/25 sm:h-36">
          <div
            className="absolute inset-0"
            style={{
              background:
                'radial-gradient(26rem 10rem at 82% 100%, color-mix(in srgb, var(--bz-a) 50%, transparent), transparent 70%), repeating-linear-gradient(135deg, color-mix(in srgb, var(--bz-hi) 7%, transparent) 0 14px, transparent 14px 28px)',
            }}
          />
          <div className="absolute right-0 top-[6%] h-[175%] w-[52%] sm:right-[4%] sm:w-[38%]">
            <Image
              src={coverArt}
              alt=""
              fill
              unoptimized
              sizes="(max-width: 640px) 52vw, 420px"
              className="object-contain object-top drop-shadow-[0_6px_0_rgb(5_10_31/0.45)]"
            />
          </div>
          <div className="absolute bottom-2.5 left-5 sm:bottom-4 sm:left-7">
            <p className="label-game text-[10px] text-[var(--bz-hi)] sm:text-xs">{t(featured === main ? 'Main' : 'Favourite')}</p>
            <p className="display text-game-stroke text-xl leading-none sm:text-3xl">{titleCaseLabel(featured.name)}</p>
            {skin ? <p className="mt-0.5 text-[11px] font-semibold text-white/75 sm:text-xs">{titleCaseLabel(skin)}</p> : null}
          </div>
        </div>
      ) : null}

      <div className="relative flex flex-wrap items-center gap-x-5 gap-y-4 p-5 sm:p-7">
        <div className="flex min-w-0 flex-1 basis-64 items-center gap-4">
          <div className="relative shrink-0">
            <span
              aria-hidden
              className={`absolute -inset-1.5 rounded-[1.4rem] blur-md ${supporter ? 'opacity-70' : 'opacity-40'}`}
              style={{ background: supporter ? 'var(--bz-a)' : nameColor }}
            />
            <Image
              src={playerIconUrl(player.icon?.id)}
              alt=""
              width={104}
              height={104}
              sizes="(max-width: 640px) 56px, 104px"
              className={`relative size-14 rounded-2xl bg-surface-2 sm:size-[104px] ${supporter ? 'ring-2 ring-[var(--bz-a)] sm:ring-[3px]' : 'ring-1 ring-border-strong'}`}
              priority
              unoptimized
            />
          </div>

          <div className="min-w-0 flex-1">
            {/* Steps down on a phone: at 4xl a name of average length filled
                the width on its own and left nothing for the avatar. Two lines
                rather than an ellipsis there, because the end of a name is
                where players put the emoji and the clan suffix. */}
            <h1
              className={`display text-game-stroke line-clamp-2 break-words text-2xl sm:line-clamp-1 sm:text-4xl lg:text-5xl${supporter ? ' bz-shimmer' : ''}`}
              style={{ color: nameColor }}
              data-text={supporter ? player.name : undefined}
            >
              {player.name}
            </h1>
            {supporter ? (
              <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                <Link href={lp('/bubble')} className="bz-supporter-badge text-[11px] sm:text-xs">
                  <svg aria-hidden viewBox="0 0 24 24" className="size-3.5 shrink-0 sm:size-4">
                    <path fill="currentColor" d="M12 2.5l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.3l-5.8 3.1 1.1-6.5L2.6 9.3l6.5-.9z" />
                  </svg>
                  <span>{t('Bubble Supporter')}</span>
                  {since ? <span className="font-semibold opacity-75">· {t('since {date}', { date: since })}</span> : null}
                </Link>
                {statusText ? (
                  <span className="inline-flex items-center gap-1 rounded-full border border-[var(--bz-a)]/45 bg-[var(--bz-a)]/10 px-2.5 py-0.5 text-[11px] font-bold text-[var(--bz-hi)] sm:text-xs">
                    <svg aria-hidden viewBox="0 0 24 24" className="size-3.5 shrink-0">
                      <path fill="currentColor" d="M4 4h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H9l-5 4v-4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z" />
                    </svg>
                    {statusText}
                  </span>
                ) : null}
                {link ? (
                  <a
                    href={link}
                    className="inline-flex items-center gap-1 rounded-full border border-[var(--bz-a)]/30 px-2.5 py-0.5 font-mono text-[11px] font-semibold text-[var(--bz-hi)]/90 hover:border-[var(--bz-a)]/60 sm:text-xs"
                  >
                    <svg aria-hidden viewBox="0 0 24 24" className="size-3.5 shrink-0" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round">
                      <path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1" />
                    </svg>
                    {link.replace(/^https?:\/\//, '')}
                  </a>
                ) : null}
              </div>
            ) : null}
            {supporter && kudos ? (
              <div className="mt-1.5">
                <ProfileKudos tag={player.tag} initial={kudos} labels={{ give: t('Give kudos'), thanks: t('Thanks!') }} />
              </div>
            ) : null}
            {/*
              On a phone Save and Share ride on the tag line as icons.

              Labelled, they were a full-width row of their own, and the hero
              -- avatar, name, two stat blocks, two buttons and three rows of
              chips -- filled the whole first screen of a 390px phone, so the
              skill score it leads into started below the fold. From `sm` up
              there is room and the labelled pair comes back beside the stats.
            */}
            <div className="mt-1 flex items-center gap-2">
              <p className="min-w-0 flex-1 truncate font-mono text-sm text-muted">
                {player.tag}
              </p>
              <div className="flex shrink-0 gap-1.5 sm:hidden">
                <FavoriteButton
                  kind="player"
                  tag={normalizeTag(player.tag)}
                  name={player.name}
                  compact
                />
                <ShareButton title={shareTitle} text={shareText} url={link} compact />
              </div>
            </div>
          </div>
        </div>

        {/*
          Always a column.
          
          This used to put the trophy card and the two buttons side by side on
          a phone, which fit while there was one stat block. There are two now
          -- trophies and Ranked -- and three things across 358px pushed Save
          and Share off the right-hand edge, clipped mid-word. The stat pair
          takes its own row and the buttons take theirs.
        */}
        <div className="flex w-full shrink-0 flex-col items-stretch gap-2.5 sm:w-auto">
          {/*
            The two numbers that say how good this account is, side by side:
            what the ladder thinks and what Ranked thinks. Trophies alone was
            half the answer, and on a smurf -- Silver I today, Mythic I at
            peak -- it was the less interesting half.
          */}
          <div className="flex flex-1 items-stretch gap-2.5 sm:flex-none">
            {/* Tighter on a phone, where six digits at 2xl with the icon
                touched the card's own edge. */}
            <div className="flex min-w-0 flex-1 flex-col items-end justify-center gap-0.5 rounded-2xl border border-border bg-surface-2/60 px-3 py-3 sm:px-5 sm:py-4">
              <span className="flex items-center gap-1.5 text-[1.375rem] font-black tabular-nums text-brand sm:gap-2 sm:text-4xl">
                <TrophyIcon className="size-5 sm:size-7" />
                {formatNumber(player.trophies)}
              </span>
              <span className="text-xs text-muted">
                {atTrophyPeak ? t('At peak') : t('Peak {highestTrophies}', { highestTrophies: formatNumber(player.highestTrophies) })}
              </span>
            </div>

            {hasRanked ? (
              <div className="flex min-w-0 flex-1 items-center justify-end gap-2 sm:gap-2.5 rounded-2xl border border-border bg-surface-2/60 px-3 py-3 sm:px-5 sm:py-4">
                {rankedArt ?? peakArt ? (
                  <Image
                    src={(rankedArt ?? peakArt) as string}
                    alt=""
                    width={44}
                    height={44}
                    className="size-8 shrink-0 object-contain sm:size-11"
                    unoptimized
                  />
                ) : null}
                <div className="min-w-0 text-right">
                  <p className="truncate text-sm font-black uppercase leading-tight text-accent sm:text-lg">
                    {player.rankedRankName ?? t('Unranked')}
                  </p>
                  <p className="truncate text-xs text-muted">
                    {atRankedPeak
                      ? t('At peak')
                      : player.highestAllTimeRankedRankName
                        ? t('Peak {highestAllTimeRankedRankName}', { highestAllTimeRankedRankName: titleCaseLabel(player.highestAllTimeRankedRankName) })
                        : t('No peak on record')}
                  </p>
                </div>
              </div>
            ) : null}
          </div>
          {/*
            The two profile actions share one row rather than taking a stacked
            slot each. Stacked, they made this card a third taller than the
            identity beside it needs, which left a band of empty space across
            the middle -- the header is a place to read a name and a trophy
            count, not a column of controls.

            Share belongs to the profile rather than to any one section of it.
            It used to sit on the trophy-progress heading, which returns null
            for anyone with fewer than two days of sampled history, so three of
            the four profiles checked on 2026-08-27 had no share button at all.
          */}
          {/*
            Quieter than the numbers above them. Save and Share were the same
            height and nearly the same weight as the trophy and Ranked blocks,
            so the first thing the eye landed on in the hero was a pair of
            controls rather than the account.
          */}
          <div className="hidden grid-cols-2 items-stretch gap-2.5 text-sm sm:grid">
            <FavoriteButton
              kind="player"
              tag={normalizeTag(player.tag)}
              name={player.name}
            />
            <ShareButton title={shareTitle} text={shareText} url={link} />
          </div>
          {/* The profile as a story image, for posting rather than linking. */}
          <ShareImageButton
            src={`/player/${encodeURIComponent(normalizeTag(player.tag))}/story`}
            fileName={`brawlzone-${normalizeTag(player.tag)}.png`}
            kind="player"
            label={t('Share my profile card')}
            className="w-full"
          />
        </div>

        <div className="flex w-full flex-wrap items-center gap-1.5 text-xs sm:gap-2 sm:text-sm">
          <span className="inline-flex items-center gap-1.5 rounded-full border border-border bg-surface-2 px-2.5 py-0.5 sm:px-3 sm:py-1 font-medium">
            <ExperienceIcon className="size-4" />{t('Level {expLevel}', { expLevel: player.expLevel })}</span>

          {/* The badge is the milestone reached (1, 25, 50, 100, 200), the
              number beside it is the exact total. */}
          {player.totalPrestigeLevel ? (
            <span className="inline-flex items-center gap-1.5 rounded-full border border-border bg-surface-2 px-2.5 py-0.5 sm:px-3 sm:py-1 font-medium">
              <PrestigeIcon total={player.totalPrestigeLevel} className="size-4" />{t('Prestige {totalPrestigeLevel}', { totalPrestigeLevel: formatNumber(player.totalPrestigeLevel) })}</span>
          ) : null}

          {/* The card belongs in the chip row rather than as a section of its
              own: it is a link to a different view of this profile, not another
              thing to read here. */}
          <Link
            href={lp(`/wrapped/${normalizeTag(player.tag)}`)}
            className="inline-flex items-center gap-1.5 rounded-full border border-border bg-surface-2 px-2.5 py-0.5 sm:px-3 sm:py-1 font-medium transition-colors hover:border-brand/60 hover:text-foreground"
          >
            <BattlesIcon className="size-4" />{t('Recent run')}</Link>

          {player.club?.tag ? (
            <Link
              href={lp(`/club/${normalizeTag(player.club.tag)}`)}
              rel={CLUB_LINK_REL}
              className="inline-flex min-w-0 items-center gap-1.5 rounded-full border border-border bg-surface-2 px-2.5 py-0.5 sm:px-3 sm:py-1 font-medium transition-colors hover:border-accent/60 hover:text-foreground"
            >
              <ClubIcon className="size-4 shrink-0" />
              {/* Club names run long and are player-authored, so this is the
                  one chip that has to be allowed to truncate. */}
              <span className="truncate">{player.club.name}</span>
            </Link>
          ) : (
            <span className="rounded-full border border-border bg-surface-2 px-2.5 py-0.5 sm:px-3 sm:py-1 text-muted">{t('No club')}</span>
          )}

          {lastOnline}

          {player.isQualifiedFromChampionshipChallenge ? (
            <span className="rounded-full border border-brand/40 bg-brand/10 px-2.5 py-0.5 sm:px-3 sm:py-1 font-medium text-brand">{t('Championship qualified')}</span>
          ) : null}
        </div>
      </div>
    </header>
  );
}

/**
 * The profile theme's colours (2026-12-02, picked in the app; lib/supporter-theme)
 * as the CSS variables the gold look reads (globals.css, .bz-supporter).
 */
function themeStyle(info: SupporterProfile): React.CSSProperties {
  const c = themeColors(info.theme);
  return {
    '--bz-hi': c.hi,
    '--bz-a': c.a,
    '--bz-mid': c.mid,
    '--bz-lo': c.lo,
    '--bz-ink': c.ink,
    '--bz-ledge': c.ledge,
  } as React.CSSProperties;
}
