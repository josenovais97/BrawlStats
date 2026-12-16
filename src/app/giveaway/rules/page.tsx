import type { Metadata } from 'next';

import { DISCORD_BONUS, ENTRIES_PER_IP_PER_DAY, GIVEAWAY, GIVEAWAY_PUBLIC, PRIZE_COUNT, prizesIn } from '@/lib/giveaway';
import { requestLocale } from '@/lib/request-locale';
import { CONTACT_EMAIL } from '@/lib/site';
import { getT } from '@/lib/t';
import { DATE_LOCALE } from '@/lib/i18n';

/** The giveaway's official rules (2026-10-27; the skins giveaway from 2026-12-03): plain language, every promise the page makes. */

export function generateMetadata(): Metadata {
  const t = getT(requestLocale());
  return {
    alternates: { canonical: '/giveaway/rules' },
    title: t('Giveaway rules'),
    ...(GIVEAWAY_PUBLIC ? {} : { robots: { index: false, follow: false } }),
  };
}

export const revalidate = 86400;

export default function GiveawayRules() {
  const t = getT(requestLocale());
  const locale = requestLocale();
  const fmt = (iso: string) =>
    new Date(iso).toLocaleString(DATE_LOCALE[locale], {
      day: 'numeric', month: 'long', year: 'numeric', hour: '2-digit', minute: '2-digit', timeZone: 'UTC', timeZoneName: 'short',
    });

  const day = (iso: string) => new Date(iso).toLocaleDateString(DATE_LOCALE[locale], { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });

  const prizes = prizesIn(GIVEAWAY.draws);
  const list = prizes.map((p) => `${p.count} × ${t(p.name)} (${day(p.validUntil)})`).join(', ');
  const dates = prizes.map((p) => `${t(p.name)}: ${p.draws.map((d) => `${day(d.at)} (×${d.winners})`).join(', ')}`).join('. ');

  const rules: [string, string][] = [
    [t('Organiser'), t('BrawlZone (brawlzone.net), an unofficial Brawl Stars fan project. Contact: {email}. The prizes come from the Supercell Creators program; the giveaway itself is not run or endorsed by Supercell, Google, Apple, YouTube, TikTok, Instagram or Discord.', { email: CONTACT_EMAIL })],
    [t('Dates'), t('Entries open {open} and close {close}.', { open: fmt(GIVEAWAY.opensAt), close: fmt(GIVEAWAY.closesAt) })],
    [t('Prize'), t('{n} prizes for Brawl Stars, with the last day each can be claimed: {list}. Each winner gets a personal link by email that adds the prize in the game. The prize cannot be swapped for cash.', { n: PRIZE_COUNT, list })],
    [t('Who can enter'), t('Anyone aged 13 or older with a Brawl Stars account, where giveaways like this are allowed. If you are under 18, a parent or guardian must know you are entering and may need to accept the prize for you. Entering is free and needs no purchase.')],
    [t('How to enter'), t('Enter your player tag and an email address at brawlzone.net/giveaway. One entry form per person, per player tag and per email address.')],
    [t('Bubble Supporters'), t('Bubble Supporters are in every draw automatically with 1 point, the same as entering here. Paying never adds points or chances. A Supporter who also enters here gets that entry\'s points instead. A Supporter who wins without an email gets their link in the Bubble app.')],
    [t('Points'), t('1 point for entering, +{discord} for confirming your entry with /giveaway in the BrawlZone Discord server (one Discord account per entry), +1 each for subscribing on YouTube and following on TikTok, Instagram, Telegram and WhatsApp, +1 for each day you finish a daily challenge puzzle, and +1 for each friend who enters with your link, with no limit. Follow points are taken on your word, and we may check the winner\'s.', { discord: DISCORD_BONUS })],
    [t('Fair play'), t('Fake tags, fake email addresses, other people\'s tags or several entries for one person are removed, along with any points they brought. At most {n} entries a day are accepted from one network. Winners are checked before being announced.', { n: ENTRIES_PER_IP_PER_DAY })],
    [t('The draws'), t('Draws are at 20:00 UTC on these dates, with the number of winners: {dates}. One entry counts for every draw. Each draw uses every entry made before it, and winners are picked at random, weighted by points (each point is one ticket). You can win each prize once: a winner leaves the later draws for that prize and stays in for the others. Winners are announced in a video and on brawlzone.net.', { dates })],
    [t('Claiming the prize'), t('We email each winner their link from {email}. If the prize is not claimed within 14 days, or the winner breaks these rules, a new winner is drawn the same way.', { email: CONTACT_EMAIL })],
    [t('Your data'), t('Your player tag and email are used only to run this giveaway. The email is seen only by the organiser, never published or shared, and deleted once the prize is delivered. Write to {email} to remove your entry at any time.', { email: CONTACT_EMAIL })],
  ];

  return (
    <div className="mx-auto max-w-2xl space-y-8">
      <h1 className="display text-3xl sm:text-4xl">{t('Giveaway rules')}</h1>
      <dl className="space-y-6">
        {rules.map(([k, v]) => (
          <div key={k}>
            <dt className="font-bold">{k}</dt>
            <dd className="mt-1 leading-relaxed text-muted">{v}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
