import type { Metadata } from 'next';
import Link from 'next/link';

import { Countdown } from '@/components/giveaway/countdown';
import { GiveawayPanel } from '@/components/giveaway/giveaway-panel';
import { GiveawayWinners, PastGiveaways } from '@/components/giveaway/giveaway-winners';
import { DISCORD_BONUS, GIVEAWAY, GIVEAWAY_PUBLIC, PRIZES, dailyRunAhead, doneWinning, drawsLeft, hasClosed, isOpen, nextDraw, notOpenYet, prizeCount, prizeNames, prizesIn, prizesLeft, skinsOf } from '@/lib/giveaway';
import { leaderboard } from '@/lib/giveaway-data';
import { getGiveawayDraws } from '@/lib/giveaway-result';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { TIKTOK_PROFILE_URL } from '@/lib/site';
import { getT } from '@/lib/t';
import { DATE_LOCALE } from '@/lib/i18n';

/**
 * The BrawlZone giveaway. Now the second one (2026-12-03): eight Whale Watch
 * Nita skins drawn on Thursdays until New Year and, since 2026-12-10, thirteen
 * Tabby Kit skins drawn on Sundays to January 17, one entry for both; Starr
 * Drops on the days between in Christmas week (2026-12-16). Tickets
 * from entering, Discord, follows, friends and the daily challenge. Built to bring visits and followers; see
 * lib/giveaway for the rules as code. The leaderboard is the hook: names and
 * points only, refreshed with the page every five minutes.
 */

const YOUTUBE_URL = 'https://www.youtube.com/@brawlzonenet?sub_confirmation=1';
const INSTAGRAM_URL = 'https://www.instagram.com/brawlzonenet/';

export function generateMetadata(): Metadata {
  const t = getT(requestLocale());
  const skins = prizeNames(skinsOf(prizesLeft()));
  return {
    alternates: { canonical: '/giveaway' },
    title: t('Brawl Stars giveaway: win free skins ({skins})', { skins }),
    description: t('Win a free Brawl Stars skin: {skins}. New winners every week. Free to enter with your player tag. More points, more chances.', { skins }),
    ...(GIVEAWAY_PUBLIC ? {} : { robots: { index: false, follow: false } }),
  };
}

/** The open/closed state flips on a date, so a few minutes stale at most. */
export const revalidate = 300;

export default async function GiveawayPage() {
  const t = getT(requestLocale());
  const lp = (path: string) => localePath(requestLocale(), path);
  const locale = requestLocale();
  const opens = new Date(GIVEAWAY.opensAt).toLocaleString(DATE_LOCALE[locale], {
    day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit', timeZone: 'UTC', timeZoneName: 'short',
  });
  const upcoming = nextDraw();
  const next = upcoming?.at ?? GIVEAWAY.closesAt;
  const prizes = prizesLeft();
  const nextLabel = new Date(next).toLocaleString(DATE_LOCALE[locale], {
    weekday: 'long', day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit', timeZone: 'UTC', timeZoneName: 'short',
  });
  const day = (iso: string) => new Date(iso).toLocaleDateString(DATE_LOCALE[locale], { day: 'numeric', month: 'short', timeZone: 'UTC' });

  const follow = (text: string) => (
    <section className="rounded-3xl bg-surface p-6 text-center sm:p-8">
      <h2 className="display text-2xl">{t('Every winner is revealed in a video')}</h2>
      <p className="mx-auto mt-2 max-w-md text-sm text-muted">{text}</p>
      <div className="mt-5 flex flex-wrap justify-center gap-3">
        <a href={YOUTUBE_URL} target="_blank" rel="noopener noreferrer" className="btn-game bg-[#ff0033] px-5 py-3 text-white [--btn-shadow:#a3001f]">YouTube</a>
        <a href={TIKTOK_PROFILE_URL} target="_blank" rel="noopener noreferrer" className="btn-game bg-white px-5 py-3 text-[#10142a] [--btn-shadow:#9aa3c0]">TikTok</a>
        <a href={INSTAGRAM_URL} target="_blank" rel="noopener noreferrer" className="btn-game bg-[#e1306c] px-5 py-3 text-white [--btn-shadow:#8f1c45]">Instagram</a>
      </div>
    </section>
  );
  const draws = await getGiveawayDraws();
  // Each prize with how many are left to win; all of them, uncounted, once it is over.
  const prizeArt = (
    <ul className={`relative mx-auto mt-6 flex w-fit items-start justify-center ${prizes.length > 2 ? 'gap-5' : 'gap-6'} sm:gap-14`}>
      {prizes.map((p) => (
        <li key={p.key} className={`relative ${p.skin ? '' : 'w-24 sm:w-48'}`}>
          {/* One height for every picture, so the names under them start on one line. */}
          <div className="relative flex h-36 items-center justify-center sm:h-60">
            {/* eslint-disable-next-line @next/next/no-img-element -- a small pre-compressed Fan Kit picture */}
            <img
              src={p.art}
              alt=""
              width={p.width}
              height={p.height}
              className={`reward-float block w-auto drop-shadow-[0_10px_24px_rgba(0,0,0,0.55)] ${p.skin ? 'h-36 sm:h-60' : 'h-24 sm:h-44'}`}
            />
            {/* By the feet on a phone, where three stand close and the top corner is the next one's face. */}
            {upcoming ? (
              <span className="display absolute -right-2 bottom-0 rotate-6 rounded-xl border-[3px] border-[#10142a] bg-brand px-2 text-xl text-brand-ink shadow-[0_4px_0_#10142a] sm:-right-8 sm:bottom-auto sm:top-0 sm:rotate-12 sm:rounded-2xl sm:px-2.5 sm:py-0.5 sm:text-3xl">
                ×{p.count}
              </span>
            ) : null}
          </div>
          <p className={`display text-game-stroke mt-2 text-center leading-tight text-white sm:text-2xl ${prizes.length > 2 ? 'text-sm' : 'text-lg'}`}>{t(p.name)}</p>
        </li>
      ))}
    </ul>
  );
  // After the last draw (2027-01-17): the skins and every winner.
  if (hasClosed()) {
    return (
      <div className="space-y-12">
        <section className="reward-stage px-5 pb-10 pt-6 text-center sm:px-10 sm:pb-12">
          <div aria-hidden className="reward-rays" />
          {prizeArt}
          <h1 className="display text-game-stroke mx-auto mt-4 max-w-2xl text-4xl leading-tight text-white sm:text-6xl">
            {t('The giveaway has ended')}
          </h1>
        </section>
        <GiveawayWinners draws={draws} />
        <PastGiveaways />
        {follow(t('Follow so you see it the moment it is out.'))}
      </div>
    );
  }

  const top = await leaderboard(10, doneWinning(draws));
  const ways = [
    { amount: '+1', title: t('Enter'), body: t('Your player tag and an email to reach you if you win.') },
    { amount: `+${DISCORD_BONUS}`, title: t('Join our Discord'), body: t('Type /giveaway with your code in the BrawlZone server.') },
    { amount: '+1', title: t('Each follow'), body: t('YouTube, TikTok, Instagram, Telegram and WhatsApp: +1 each.') },
    { amount: '+1', title: t('Every day'), body: t('Finish a daily challenge puzzle. One point a day.') },
    { amount: '+1', title: t('Each friend'), body: t('Every friend who enters with your link. No limit.') },
  ];

  return (
    <div className="space-y-12">
      <section className="reward-stage px-5 pb-10 pt-6 text-center sm:px-10 sm:pb-12">
        <div aria-hidden className="reward-rays" />
        <p className="inline-flex items-center gap-2 rounded-full bg-black/35 px-3 py-1.5 text-sm font-semibold">
          <span className="live-dot" />
          {t('Next draw in')} <Countdown to={next} />
          {upcoming ? <span className="hidden text-brand sm:inline">· {t(PRIZES[upcoming.prize].name)}</span> : null}
        </p>
        {prizeArt}
        <h1 className="display text-game-stroke mx-auto mt-4 max-w-2xl text-4xl leading-tight text-white sm:text-6xl">
          {t('Win a free Brawl Stars skin')}
        </h1>
        <p className="mx-auto mt-3 max-w-md text-white/80">
          {t('{n} prizes left to win. Enter once, for free, and you are in every draw. Next draw: {date}.', { n: prizeCount(drawsLeft()), date: nextLabel })}
        </p>
        {dailyRunAhead() ? (
          <p className="mx-auto mt-4 w-fit rounded-full bg-brand px-4 py-1.5 text-sm font-bold text-brand-ink">
            {t('Free skins and Starr Drops: a draw every day from December 20 to 27.')}
          </p>
        ) : null}
        {/* A line of dates per prize, the next draw lit. */}
        <dl className="mx-auto mt-5 max-w-2xl space-y-3 text-sm">
          {prizesIn(GIVEAWAY.draws).map((p) => (
            <div key={p.key}>
              <dt className="font-semibold text-white/80">{t(p.name)}</dt>
              <dd className="mt-1.5 flex flex-wrap justify-center gap-2">
                {p.draws.map((d) => {
                  const done = Date.parse(d.at) < Date.parse(next);
                  return (
                    <span key={d.at} className={`rounded-full px-3 py-1 font-semibold ${done ? 'bg-black/25 text-white/50 line-through' : d.at === next ? 'bg-brand text-brand-ink' : 'bg-black/35 text-white'}`}>
                      {day(d.at)} · ×{d.winners}
                    </span>
                  );
                })}
              </dd>
            </div>
          ))}
        </dl>
      </section>

      {/* Straight after the prize (2026-10-30): below the points cards the form
          sat two phone screens down, and 178 visits in three days gave about
          ten entries. The cards explain the extra points underneath. */}
      <section id="enter" className="mx-auto max-w-xl">
        <GiveawayPanel
          open={GIVEAWAY_PUBLIC && isOpen()}
          closedNote={notOpenYet() ? t('Entries open at {time}.', { time: opens }) : undefined}
        />
      </section>

      <GiveawayWinners draws={draws} />
        <PastGiveaways />

      <section className="space-y-4">
        <h2 className="display text-2xl">{t('How to get points')}</h2>
        <ul className="grid gap-4 sm:grid-cols-2 lg:grid-cols-5">
          {ways.map((w) => (
            <li key={w.title} className="reward-tile p-5">
              <p className="display text-game-stroke text-5xl leading-none text-brand">{w.amount}</p>
              <p className="display mt-3 text-xl text-white">{w.title}</p>
              <p className="mt-1 text-sm text-white/75">{w.body}</p>
            </li>
          ))}
        </ul>
        <p className="text-sm text-muted">
          {t('Every point is a ticket in the draw: someone with 10 points is 10 times as likely to win as someone with 1.')}{' '}
          {t('You can win each prize once: after that you stay in the draws for the others.')}{' '}
          {t('Bubble Supporters are in every draw automatically, with 1 point.')}
        </p>
      </section>

      {follow(t('Follow so you see it the moment it is out, and claim your follow points on your entry page above.'))}

      <section className="space-y-4">
        <h2 className="display text-2xl">{t('Most points right now')}</h2>
        {top.length ? (
          <ol className="divide-y divide-border overflow-hidden rounded-2xl bg-surface">
            {top.map((row, i) => (
              <li key={`${row.playerName}-${i}`} className={`flex items-center gap-4 px-4 py-3 ${i === 0 ? 'bg-brand/10' : ''}`}>
                <span className={`display w-8 text-2xl ${i === 0 ? 'text-brand' : 'text-muted'}`}>{i + 1}</span>
                <span className="min-w-0 flex-1 truncate font-semibold">{row.playerName}</span>
                <span className="display text-xl">{t('{n} pts', { n: row.points })}</span>
              </li>
            ))}
          </ol>
        ) : (
          <p className="rounded-2xl bg-surface p-5 text-sm text-muted">{t('Nobody yet. Enter now and you are first.')}</p>
        )}
        <p className="text-sm text-muted">
          {t('More points, more chances. Winners are drawn at random every week.')}{' '}
          <Link href={lp('/giveaway/rules')} className="font-semibold text-brand hover:underline">{t('Read the full rules')}</Link>
        </p>
      </section>

      <p className="text-xs leading-relaxed text-muted">
        {t('Run by BrawlZone, an unofficial fan project. The prizes come from the Supercell Creators program; the giveaway itself is not run or endorsed by Supercell, Google, Apple, YouTube, TikTok, Instagram or Discord.')}
      </p>
    </div>
  );
}
