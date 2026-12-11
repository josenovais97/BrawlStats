import type { Metadata } from 'next';
import { ChevronDown } from 'lucide-react';

import { AdsterraNative } from '@/components/ads/site-ads';
import { GiveawayBanner } from '@/components/giveaway/giveaway-banner';
import { RewardsAppCard } from '@/components/rewards/app-card';
import { ClaimNudge } from '@/components/rewards/claim-nudge';
import { DailyGift } from '@/components/rewards/daily-gift';
import { DropOdds } from '@/components/rewards/drop-odds';
import { LastChecked } from '@/components/rewards/last-checked';
import { NotifyButton } from '@/components/rewards/notify-button';
import { JsonLd, breadcrumbSchema, faqSchema } from '@/components/seo/structured-data';
import { relativeTime } from '@/lib/format';
import { RewardArt } from '@/components/rewards/reward-art';
import { ClaimSummary, RewardFlag } from '@/components/rewards/claim-tracker';
import { getDailyGift, getFreeRewards, LIVE_DAYS, rewardArt, type FreeReward } from '@/lib/free-rewards';
import { BLACK_FRIDAY, dayLabel, isHomeScreenGift, storeNow } from '@/lib/store-daily';
import { dropForReward, getStarrDrops } from '@/lib/starr-drops';
import { currentMonth, TELEGRAM_URL, WHATSAPP_URL } from '@/lib/site';
import { HTML_LANG } from '@/lib/i18n';
import { getT } from '@/lib/t';
import { requestLocale } from '@/lib/request-locale';

/**
 * Free Brawl Stars rewards (2026-10-27): every free reward link Supercell
 * hands out, as soon as `brawlzone-rewards` finds it.
 *
 * The job had been posting each one to TikTok, YouTube, Instagram, Discord
 * and WhatsApp since 2026-10-21 while the site itself had nowhere to send
 * anyone, and "free rewards" is one of the most searched things about the
 * game. The FAQ is the other half of the page: the game itself takes no codes
 * (Supercell's store sometimes does, 2026-11-24), and the searches for them
 * mostly find gem generators.
 */

const DISCORD_URL = 'https://discord.gg/964EMQBBUJ';

export function generateMetadata(): Metadata {
  const t = getT(requestLocale());
  return {
    alternates: { canonical: '/rewards' },
    title: t('Free Brawl Stars rewards today ({v}): every claim link', { v: currentMonth() }),
    description: t('Every free reward link Supercell gives out, posted as soon as it appears: boxes, credits, power points. Tap Claim and it goes to your account. No generators.'),
  };
}

/** The feed changes when the job posts, so five minutes behind it at most. */
export const revalidate = 300;

export default async function RewardsPage() {
  const t = getT(requestLocale());
  // The drop tables are cached for twelve hours, well past this page's five
  // minutes, so they cost the wiki nothing extra.
  const [{ live, earlier }, drops, daily] = await Promise.all([getFreeRewards(), getStarrDrops(), getDailyGift()]);
  const drop = drops ? dropForReward(live.map((r) => r.name), drops.types) : null;

  const { day, blackFriday } = storeNow();
  const lang = HTML_LANG[requestLocale()];
  const faq = [
    ...(blackFriday
      ? [
          {
            question: t('Are there free Brawl Stars rewards on Black Friday 2026?'),
            answer: t('Supercell\'s store runs Black Friday from November 27 to 30, 2026. It says to look out for QR codes from creators that unlock freebies, and does not say which ones. Every one we find is listed on this page.'),
          },
        ]
      : []),
    {
      question: t('Are there Brawl Stars codes for free gems?'),
      answer: t('Not in the game. Free rewards come as links from Supercell that add the reward to your account, and its store sometimes takes store codes that Supercell or creators share. You enter those only at store.supercell.com/brawlstars, signed in with your Supercell ID. Any other site that asks for a code, your login or a survey to get free gems is a scam.'),
    },
    {
      question: t('Why does the game say the reward expired or was already claimed?'),
      answer: t('Each link works for a limited time and usually once per account. Supercell does not say for how long, so a link here can stop working before it leaves the list. If it has expired, it is gone for everyone.'),
    },
    {
      question: t('What is the free daily reward in the Brawl Stars store?'),
      answer: t('Supercell\'s web store for Brawl Stars has one free reward a day, such as coins, power points, bling, credits or a Chaos Drop. Sign in at store.supercell.com/brawlstars with your Supercell ID and claim it, and it goes to your game account. It changes every day at 08:00 UTC, so one you miss is gone.'),
    },
    {
      question: t('Are these links safe?'),
      answer: t('They are Supercell\'s own links, from link.brawlstars.com or store.supercell.com, and this page shows no other kind. Claiming opens Brawl Stars and never asks for your password. BrawlZone never asks for your account either.'),
    },
    {
      question: t('Where do the links come from?'),
      answer: t('Supercell shares them on its own channels, often during events or after a live stream. BrawlZone checks for new ones every few minutes and posts them here and on Discord, WhatsApp, YouTube, TikTok and Instagram.'),
    },
  ];

  const [hero, ...more] = live;

  return (
    <div className="space-y-12">
      <JsonLd data={breadcrumbSchema([{ name: 'Free rewards', path: '/rewards' }])} />
      <JsonLd data={faqSchema(faq)} />
      <ClaimNudge vapidKey={process.env.VAPID_PUBLIC_KEY ?? ''} discordUrl={DISCORD_URL} />

      <div className="max-w-2xl space-y-2">
        <h1 className="display text-3xl leading-tight sm:text-4xl">{t('Free Brawl Stars rewards')}</h1>
        <p className="text-muted">{t('Every free reward link Supercell gives out, as soon as it appears. Open this page on the phone with Brawl Stars, tap Claim, and the reward goes straight to your account.')}</p>
        <LastChecked />
      </div>

      <DailyGift gift={daily} day={day}>
        <p className="text-sm text-white/75">{t('Supercell\'s own store gives one free reward a day. Sign in with your Supercell ID and claim it before it changes.')}</p>
      </DailyGift>

      {blackFriday ? (
        <section className="flex flex-col gap-3 rounded-2xl border-2 border-ink bg-surface p-5 sm:flex-row sm:items-center sm:justify-between">
          <div className="max-w-2xl space-y-1">
            <h2 className="display text-xl">
              {t('Supercell Store Black Friday: {from} to {to}', { from: dayLabel(BLACK_FRIDAY.from, lang), to: dayLabel(BLACK_FRIDAY.to, lang) })}
            </h2>
            <p className="text-sm text-muted">{t('Supercell says to look out for QR codes from creators that unlock freebies. Every one we find goes on this page.')}</p>
          </div>
          <a href={BLACK_FRIDAY.url} target="_blank" rel="noopener noreferrer nofollow" className="shrink-0 text-sm font-semibold text-brand hover:underline">
            {t('Supercell\'s Black Friday page')}
          </a>
        </section>
      ) : null}

      {/* What this phone has claimed of the live ones (2026-11-11). */}
      <ClaimSummary ids={live.map((r) => r.id)} />
      {hero ? <RewardStage reward={hero} total={live.length} /> : <EmptyStage />}

      <RewardsAppCard />

      <GiveawayBanner from="rewards" />

      {more.length ? (
        <section className="space-y-4">
          <h2 className="display text-2xl">{t('More free rewards live now')}</h2>
          <ul className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {more.map((r) => (
              <li key={r.id} className="reward-tile flex items-center gap-4 p-4">
                <RewardArt src={r.art} fallback={r.fallbackArt} size={88} className="size-20 shrink-0 object-contain drop-shadow-[0_6px_8px_rgb(0_0_0/0.5)]" />
                <div className="min-w-0 flex-1 space-y-2">
                  <p className="display text-game-stroke truncate text-xl text-white">{r.name}</p>
                  <RewardFlag id={r.id} postedAt={r.postedAt} />
                  <p className="text-xs text-muted">{t('Found {when}', { when: relativeTime(new Date(r.postedAt)) })}</p>
                  {isStoreFreebie(r.url) ? (
                    <p className="text-xs text-muted">{t('Opens the Supercell Store. Sign in with Supercell ID to claim it.')}</p>
                  ) : null}
                  {isHomeScreenGift(r.url) ? <HomeScreenSteps /> : null}
                  <ClaimButton url={r.url} id={r.id} small />
                </div>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      {/* Site ad (2026-12-03): after the rewards, never between a reward and its Claim button. */}
      <AdsterraNative unit="nativeMid" />

      {hero ? <FollowBand /> : null}

      {drops && drop ? <DropOdds data={drops} drop={drop} /> : null}

      <section className="space-y-5">
        <h2 className="display text-2xl">{t('How to claim a free reward')}</h2>
        <ol className="grid gap-4 sm:grid-cols-3">
          {[
            t('Open this page on the phone where Brawl Stars is installed and logged in to your account.'),
            t('Tap Claim. The link opens Brawl Stars by itself.'),
            t('Accept the reward in the game. It lands in your account straight away.'),
          ].map((step, i) => (
            <li key={step} className="flex gap-4 rounded-2xl bg-surface p-5">
              <span aria-hidden className="display text-game-stroke text-5xl leading-none text-brand">{i + 1}</span>
              <span className="text-sm leading-relaxed">{step}</span>
            </li>
          ))}
        </ol>
        <p className="text-sm text-muted">{t('Playing on more than one account? The game claims it for the one that is open, so switch first.')}</p>
      </section>

      {earlier.length ? (
        <section className="space-y-4">
          <h2 className="display text-2xl">{t('Earlier rewards')}</h2>
          <p className="text-sm text-muted">{t('Older than {n} days. They may have expired, but some still work, so try them.', { n: LIVE_DAYS })}</p>
          <ul className="divide-y divide-border rounded-2xl bg-surface">
            {earlier.map((r) => (
              <li key={r.id} className="flex items-center gap-4 px-4 py-3">
                <RewardArt src={r.art} fallback={r.fallbackArt} size={48} className="size-11 shrink-0 object-contain opacity-60 grayscale" />
                <div className="min-w-0 flex-1">
                  <p className="truncate font-semibold">{r.name}</p>
                  <p className="text-xs text-muted">{t('Found {when}', { when: relativeTime(new Date(r.postedAt)) })}</p>
                </div>
                <RewardFlag id={r.id} postedAt={r.postedAt} />
                <a href={r.url} target="_blank" rel="noopener noreferrer nofollow" data-claim data-reward-id={r.id} data-umami-event="reward_claim" data-umami-event-from="earlier" className="shrink-0 text-sm font-semibold text-brand hover:underline">
                  {t('Try it')}
                </a>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <section className="space-y-3">
        <h2 className="display text-2xl">{t('Questions')}</h2>
        {faq.map((f) => (
          <details key={f.question} className="group rounded-2xl bg-surface p-5 open:bg-surface-2">
            <summary className="cursor-pointer list-none font-semibold marker:hidden">
              <span className="flex items-center justify-between gap-4">
                {f.question}
                <ChevronDown aria-hidden className="size-5 shrink-0 text-muted transition-transform group-open:rotate-180" />
              </span>
            </summary>
            <p className="mt-3 text-sm leading-relaxed text-muted">{f.answer}</p>
          </details>
        ))}
      </section>

      <p className="text-xs leading-relaxed text-muted">
        {t('Rewards are given by Supercell, not by BrawlZone, and Supercell decides how long each one lasts. Unofficial fan project, not affiliated with Supercell.')}
      </p>
    </div>
  );
}

/** The newest live reward, as the game's own reward screen. */
function RewardStage({ reward, total }: { reward: FreeReward; total: number }) {
  const t = getT(requestLocale());
  return (
    <section className="reward-stage px-5 pb-10 pt-6 sm:px-10 sm:pb-12" aria-labelledby="reward-now">
      <div aria-hidden className="reward-rays" />
      <div className="flex flex-wrap items-center justify-between gap-3 text-sm font-semibold">
        <span className="inline-flex items-center gap-2 rounded-full bg-black/35 px-3 py-1.5">
          <span className="live-dot" />
          {t('Live, found {when}', { when: relativeTime(new Date(reward.postedAt)) })}
        </span>
        {total > 1 ? (
          <span className="rounded-full bg-brand px-3 py-1.5 text-brand-ink">{t('{n} free rewards to claim', { n: total })}</span>
        ) : null}
      </div>
      <div className="mx-auto flex max-w-md flex-col items-center pt-6 text-center">
        <RewardArt src={reward.art} fallback={reward.fallbackArt} size={260} className="reward-float size-52 object-contain sm:size-64" />
        <p className="mt-4 text-sm font-semibold text-white/70">{t('Free reward')}</p>
        <h2 id="reward-now" className="display text-game-stroke mt-1 text-4xl leading-none text-white sm:text-6xl">{reward.name}</h2>
        <span className="mt-2 empty:hidden">
          <RewardFlag id={reward.id} postedAt={reward.postedAt} />
        </span>
        <div className="mt-8 w-full max-w-xs">
          <ClaimButton url={reward.url} id={reward.id} />
        </div>
        <p className="mt-3 text-xs text-white/60">
          {isStoreFreebie(reward.url)
            ? t('Opens the Supercell Store. Sign in with Supercell ID to claim it.')
            : t('Opens Brawl Stars. An official Supercell link.')}
        </p>
        {isHomeScreenGift(reward.url) ? <HomeScreenSteps /> : null}
      </div>
    </section>
  );
}

/** Nothing live: the stage stays, locked, and the way to the next one is right on it. */
function EmptyStage() {
  const t = getT(requestLocale());
  return (
    <section className="reward-stage px-5 py-10 text-center sm:px-10">
      <div aria-hidden className="reward-rays opacity-40" />
      {/* eslint-disable-next-line @next/next/no-img-element -- same art as above */}
      <img src={rewardArt('Mega Box')} alt="" width={200} height={200} className="reward-locked mx-auto size-44 object-contain" />
      <h2 className="display text-game-stroke mt-4 text-3xl text-white sm:text-4xl">{t('No other free reward right now')}</h2>
      <p className="mx-auto mt-3 max-w-md text-sm text-white/75">{t('Supercell drops them a few times a month, often during events. Follow below and you will hear about the next one the minute it appears.')}</p>
      <div className="mt-6 flex flex-wrap justify-center gap-3">
        <FollowButtons />
      </div>
    </section>
  );
}

function FollowBand() {
  const t = getT(requestLocale());
  return (
    <section className="flex flex-col gap-5 rounded-2xl bg-surface p-6 sm:flex-row sm:items-center sm:justify-between">
      <div className="max-w-md space-y-1">
        <h2 className="display text-2xl">{t('Get the next one first')}</h2>
        <p className="text-sm text-muted">{t('Get a notification on this phone, or follow a channel: a new link goes out the moment it is found, often hours before other sites have it.')}</p>
      </div>
      <div className="flex flex-wrap gap-3">
        <FollowButtons />
      </div>
    </section>
  );
}

function FollowButtons() {
  const t = getT(requestLocale());
  return (
    <>
      {/* The public key is read at render; the private one never leaves the server. */}
      <NotifyButton vapidKey={process.env.VAPID_PUBLIC_KEY ?? ''} />
      <a href={WHATSAPP_URL} target="_blank" rel="noopener noreferrer" className="btn-game inline-flex items-center gap-2 bg-[#25d366] px-5 py-3 text-[#06260f] [--btn-shadow:#12803c]">
        {t('WhatsApp channel')}
      </a>
      <a href={TELEGRAM_URL} target="_blank" rel="noopener noreferrer" data-umami-event="telegram_open" data-umami-event-from="rewards" className="btn-game inline-flex items-center gap-2 bg-[#2aabee] px-5 py-3 text-[#04243a] [--btn-shadow:#14699a]">
        {t('Telegram channel')}
      </a>
      <a href={DISCORD_URL} target="_blank" rel="noopener noreferrer" className="btn-game inline-flex items-center gap-2 bg-[#5865f2] px-5 py-3 text-white [--btn-shadow:#343c9e]">
        {t('Discord server')}
      </a>
    </>
  );
}

/**
 * A gift from the Supercell Store (2026-11-06, the first was 10x Gems):
 * claimed on the store's website with Supercell ID, not by a voucher link
 * that opens the game, so its card says so.
 */
function isStoreFreebie(url: string): boolean {
  return /^https:\/\/store\.supercell\.com\//.test(url);
}

/** How to claim a gift the store gives for adding it to the home screen (2026-11-24). */
function HomeScreenSteps() {
  const t = getT(requestLocale());
  return (
    <ol className="mt-3 list-decimal space-y-1 pl-5 text-left text-xs leading-relaxed text-white/80">
      <li>{t('Tap Claim. The store opens: sign in with your Supercell ID.')}</li>
      <li>{t('Add the store to your home screen. Android: in Chrome, tap the ⋮ menu, then Add to Home screen or Install app. iPhone: in Safari, tap Share, then Add to Home Screen.')}</li>
      <li>{t('Open the store from its new icon and claim the gift there.')}</li>
    </ol>
  );
}

/** The game's green claim button, in the site's btn-game shape. */
function ClaimButton({ url, id, small = false }: { url: string; id: string; small?: boolean }) {
  const t = getT(requestLocale());
  return (
    <a
      href={url}
      target="_blank"
      rel="noopener noreferrer nofollow"
      data-claim
      data-haptic="success"
      data-reward-id={id}
      data-umami-event="reward_claim"
      data-umami-event-from={small ? 'tile' : 'hero'}
      className={`btn-game inline-flex items-center justify-center bg-[#3ddc63] text-[#0b2a14] [--btn-shadow:#1a7a33] hover:bg-[#52e676] ${
        small ? 'px-4 py-2 text-base' : 'w-full px-8 py-4 text-3xl'
      }`}
    >
      {t('Claim')}
    </a>
  );
}
