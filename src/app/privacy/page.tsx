import type { Metadata } from 'next';
import { BellRing, Database, HardDrive, Megaphone, Server, Shield, Smartphone, Trash2, User } from 'lucide-react';
import Link from 'next/link';

import { PageHeading, SectionHeading } from '@/components/ui/section-heading';
import { CONTACT_EMAIL } from '@/lib/site';
import { getT } from '@/lib/t';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';

/**
 * What the site and the app collect, which is very little.
 *
 * Written as a description of the build rather than as a legal document,
 * because a policy that does not match the code is worse than none: it teaches
 * the one reader careful enough to check that the page is decoration. Every
 * claim here is something in this repository — the storage keys are the ones
 * `grep` finds, the third-party hosts are the ones `next.config.ts` allows, and
 * the analytics script is the one `layout.tsx` loads.
 *
 * It exists because the site now distributes software. An APK asks for more
 * trust than a web page, and "we collect nothing" is worth stating precisely
 * when it happens to be true.
 */

export const metadata: Metadata = {
  alternates: { canonical: '/privacy' },
  title: 'Privacy Policy',
  description:
    'What BrawlZone and the BrawlZone Bubble app store, what they do not, and what the app sends. No accounts, and the app\'s ads can be removed for good.',
};

const NOTHING = [
  'No account, because there is nothing to sign in to.',
  'No cookies of our own. The website\'s ads may set some, and in Europe only after you agree.',
  'No trackers beyond ad services: Adsterra and Google AdSense on the website, and Google AdMob for the banner in the Google Play app.',
  'No email address, name, phone number or payment details — none are ever asked for.',
];

/** Bump when the policy text changes; shown at the bottom of the page. */
const UPDATED = '2026-12-16';

export default function PrivacyPage() {
  const t = getT(requestLocale());
  const lp = (path: string) => localePath(requestLocale(), path);
  return (
    <div className="space-y-12">
      {/* "Privacy Policy" by name, at the top: Google Play rejects a policy page without that heading (2026-11-09). */}
      <PageHeading
        title={t('Privacy Policy')}
        subtitle={t('We collect very little, and this page says exactly what. Every claim below is something you can check in the source.')}
      />
      {/* A translation of a legal page is a courtesy; the English is the text. */}
      {requestLocale() !== 'en' ? (
        <p className="text-sm text-muted">
          {t('This page is a translation. If it differs from the English version, the English version applies.')}{' '}
          <Link href={'/privacy'} className="font-semibold text-brand hover:underline">
            English
          </Link>
        </p>
      ) : null}

      <section className="card card-glow p-6 sm:p-8">
        <div className="flex gap-4">
          <Shield className="size-6 shrink-0 text-brand" />
          <div>
            <h2 className="font-bold">{t('The short version')}</h2>
            <ul className="mt-3 space-y-2">
              {NOTHING.map((line) => (
                <li key={line} className="flex gap-2.5 text-sm leading-relaxed text-muted">
                  <span aria-hidden className="mt-2 size-1.5 shrink-0 rounded-full bg-brand/60" />
                  <span>{t(line)}</span>
                </li>
              ))}
            </ul>
          </div>
        </div>
      </section>

      <section className="card p-6">
        <div className="flex gap-4">
          <User className="size-6 shrink-0 text-brand" />
          <div className="space-y-2 text-sm leading-relaxed text-muted">
            <h2 className="font-bold text-foreground">{t('Who we are')}</h2>
            <p>{t('BrawlZone (brawlzone.net) and the BrawlZone Bubble Android app are made by Novais Labs, an independent developer in Portugal. This policy covers both. Contact:')}{' '}
              <a
                href={lp(`mailto:${CONTACT_EMAIL}`)}
                className="font-semibold text-foreground underline underline-offset-2"
              >
                {CONTACT_EMAIL}
              </a>
              .
            </p>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Analytics')}
          subtitle={t('Our own counter, plus Google Analytics.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <Server className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('Page views are counted by')}{' '}
                <a
                  href="https://umami.is"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('Umami')}</a>{t(', running on the same server as the site rather than at a third party. It sets no cookies and stores no personal data, so it needs no consent.')}</p>
              <p>{t('It records the page, the referrer, and coarse details your browser sends anyway: country, browser, operating system, screen size. It does not record IP addresses, and nothing links one visit to another or to a person.')}</p>
              <p>
                {/* Named because a reader is entitled to know what is being counted, and
                    because these are visible in the page source regardless. */}{t('A few named events are also counted, all of them anonymous: installing the web app, opening it, tapping the Android download, tapping the buttons that lead into the Google Play test, and sharing a page as a picture. The download event carries which page it came from and which version was offered, so an upgrade can be told apart from a first install. Nothing else.')}</p>
              <p>{t('The website also uses')}{' '}
                <a
                  href="https://policies.google.com/technologies/partner-sites"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('Google Analytics')}</a>{t(' to measure visits in aggregate, which advertising partners use to judge the site. It may set cookies. Visitors in the EEA, the UK and Switzerland are asked first, through the same Google consent message as the ads below; until they agree, no analytics cookies are set. The Bubble panel and the Android app do not load it.')}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Advertising')}
          subtitle={t('On the website, and in the Google Play app.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <Megaphone className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('The website shows ads served by Google AdSense, which pay for the server. Third-party vendors, including Google, use cookies to serve ads based on a visitor\'s earlier visits to this website or other websites. Google\'s advertising cookies let it and its partners show ads based on visits to this site and other sites on the internet. Visitors in the EEA, the UK and Switzerland are asked first, through Google\'s consent message, and can refuse.')}</p>
              <p>{t('You can turn off personalised ads in')}{' '}
                <a
                  href="https://adssettings.google.com"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('Google\'s ad settings')}</a>{t(', and some other ad companies\' cookies at')}{' '}
                <a
                  href="https://optout.aboutads.info"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >aboutads.info</a>{t('. How Google uses this data is explained in')}{' '}
                <a
                  href="https://policies.google.com/technologies/partner-sites"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('Google\'s own policy')}</a>
                .
              </p>
              {/* 2026-12-03: Adsterra on the website, after AdSense's third refusal. */}
              <p>{t('Since December 2026 the website also shows ads from Adsterra. It and its partners receive the visitor\'s IP address and browser details, and may use cookies to choose and measure ads. In the EEA, the UK and Switzerland none of its code loads until you tap Accept on the site\'s ad message. The Ad choices link at the bottom of every page changes the answer. Its own policy:')}{' '}
                <a href="https://adsterra.com/privacy-policy-managed/" target="_blank" rel="noopener noreferrer" className="font-semibold text-foreground underline underline-offset-2">Adsterra</a>
                .
              </p>
              {/* 1.46 (2026-11-27): one AdMob banner in the Google Play app; 2.4 (2026-12-21) adds full-screen ads between screens. */}
              <p>{t('Since version 1.46, the Google Play version of the BrawlZone Bubble app shows ads on its own screens, served by Google AdMob: a banner, videos you can choose to watch for a reward and, since 2.4, a full-screen ad between some screens. The bubble, its panel and the widgets show no ads. AdMob collects the device\'s IP address (for an approximate location), the Android advertising ID, how the ad is seen and tapped, and diagnostic data, to show and measure ads and to prevent fraud. In the EEA, the UK and Switzerland the app asks first, through Google\'s consent message, and its Settings have a link to change the answer. The advertising ID can be reset or deleted in Android\'s settings. Bubble Supporter, a one-time purchase, removes the banner and the full-screen ads for good.')}</p>
              <p>{t('Our TikTok and YouTube channels are published from our own server: BrawlZone uses YouTube API Services only to upload its own videos to its own channel, and reads no data from visitors\' YouTube or Google accounts. YouTube\'s use of data is covered by the')}{' '}
                <a
                  href="https://www.youtube.com/t/terms"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('YouTube Terms of Service')}</a>{t(' and the')}{' '}
                <a
                  href="https://policies.google.com/privacy"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('Google Privacy Policy')}</a>.
              </p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Notifications and the giveaway')}
          subtitle={t('Only if you ask for them, and only what they need.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <BellRing className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('If you tap "Notify me" on the free rewards page, your browser gives us an address at its own push service (Google\'s, Apple\'s or Mozilla\'s) and two keys, and we store them with the page\'s language. They identify a browser, not a person, and are used only to tell you about new free rewards. Tap "Turn off" on the same page, or block notifications in your browser, and the subscription is deleted.')}</p>
              <p>{t('If you enter the giveaway, we store your player tag, the email you give and a scrambled, daily-changing code made from your network address (to stop one network creating fake entries). The email is used only to contact the winner, is never published or shared, and is deleted once the prize is delivered.')}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('What stays in your browser')}
          subtitle={t('Kept on your device, never sent anywhere.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <HardDrive className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('A handful of preferences live in your browser\'s local storage: saved players and clubs, recent searches, saved rosters, whether you dismissed the install prompt, and — in the Android app\'s panel — the game mode and map you last looked at.')}</p>
              <p>{t('These never leave your device. They are not synced, not backed up by us, and not readable by the server. Clearing your browser data removes them, and the site works without them.')}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Looking up a player')}
          subtitle={t('We keep the public game profile, never who searched for it.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <Database className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('Searching a player tag, on the site or in the app, sends it to the official Brawl Stars API to fetch that profile. The public game stats that come back (player name, tag, trophies, rank and brawler counts) are saved once a day so the profile can show progress over time, and the account joins the pool sampled for statistics. Nothing about the person searching is stored: no IP address, no device, no link between a search and whoever made it.')}</p>
              <p>{t('We also count how many times each profile is opened each day, so its owner can see their profile views in the Bubble app. Only the number is kept, never who opened it.')}</p>
              <p>{t("Kudos given on a Supporter's profile are counted the same way: only the numbers, never who gave them.")}</p>
              <p>{t('Separately, BrawlZone samples public profiles and battle logs from that same official API to build the statistics the site is for — tier lists, map picks, matchups. That data is public in the game, is stored as aggregates rather than as a dossier on any player, and is bounded by retention windows. There is more about where it comes from on the')}{' '}
                <Link href={lp('/about')} className="font-semibold text-foreground underline underline-offset-2">{t('about page')}</Link>
                .
              </p>
              <p>{t('If your profile appears in the sampled data and you would rather it did not, email')}{' '}
                <a
                  href={lp(`mailto:${CONTACT_EMAIL}`)}
                  className="font-semibold text-foreground underline underline-offset-2"
                >
                  {CONTACT_EMAIL}
                </a>{' '}{t('with your tag and it will be excluded.')}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('The Android app')}
          subtitle={t('No account. It reads the screen only if you turn on the draft reader.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <Smartphone className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('The bubble needs')}{' '}<span className="font-semibold text-foreground">{t('Display over other apps')}</span>{' '}{t('so it can draw on top of the game. That permission lets it put pixels on your screen; it does not let it read them. The app does not read your game account, your files, your contacts or your other apps.')}</p>
              {/* 2.4 (2026-12-21): the draft reader, a beta for Bubble Supporters. */}
              <p>{t('Since version 2.4, Bubble Supporters can turn on the draft reader (beta). It stays off until you turn it on, and Android asks you before the app can see the screen; while the screen is shared, Android shows it, and you can stop it at any time. While it is on, the app looks at the draft screen on your phone to fill in the bans, picks and map in the panel. The pictures are read on the phone and are never recorded or sent.')}</p>
              {/* 2.7: recording the screen from the same share. */}
              <p>{t("Since version 2.7, Bubble Supporters can also record their games. It only records when you press Record, after Android has asked you. The video is saved to your phone's gallery and is never sent to us. The sound is the game's own; the app never uses the microphone. Anything that shows on the screen while you record, such as notifications, is in the video.")}</p>
              <p>{t('If you enter your player tag, the app sends it to brawlzone.net to show your profile, your brawlers and what to upgrade next, exactly as the site does for a search (see above). The tags you have used, with their player names, and your settings are kept on your phone so you can switch accounts; they are removed when you uninstall the app or clear its data, and a long press removes one.')}</p>
              {/* What the 1.40 app sends on its own (2026-11-09): the hourly check, the post-game check, friends, name search, share cards. */}
              <p>{t("With a tag set, the app asks brawlzone.net for that player's public Ranked standing about once an hour, and for the newest Ranked game every two minutes while the bubble is on screen. The widgets, the daily goal, the post-game review and the notifications are made from those answers; the notifications are created on your phone, with no push service.")}</p>
              <p>{t("Friends you add are player tags too, looked up the same way and kept only on your phone. A name typed into a tag field is sent to the site's player search to find the tag. Share cards are drawn by brawlzone.net from the same public game data.")}</p>
              {/* 1.42 friend invites: the only friends data the server keeps. */}
              <p>{t("If you share a friend invite, brawlzone.net keeps your player tag with the invite code, and the tag of each player who opens it in the app, so both of you are added to each other's friends. Nothing else about either player is stored.")}</p>
              {/* 1.42 squad feed: reactions are the only feed data the server keeps. */}
              <p>{t("If you react to a post in the app's squad feed, brawlzone.net keeps your player tag, your in-game name, the emoji and which post it was on for 30 days, so your friends can see it. The posts themselves are made on your phone from public game data.")}</p>
              {/* 1.43: friend suggestions from the battle log, and anonymous app usage events. */}
              <p>{t("To suggest friends, the app asks brawlzone.net which players were on your team more than once in your recent games. That reads the same public battle log and nothing is stored.")}</p>
              <p>{t("The app sends anonymous usage events to the site's own analytics (Umami): which screens and features are used, such as finishing setup or starting the bubble, with a random install number made on your phone. Never your player tag, your name or your friends. Reinstalling the app makes a new number.")}</p>
              <p>{t('Its panel is a web view of')}{' '}
                <Link
                  href={lp('/bubble/panel')}
                  className="font-semibold text-foreground underline underline-offset-2"
                >{t('a page on this site')}</Link>{t(', so opening it counts as an anonymous page view here and nothing more. All traffic is encrypted (HTTPS). Apart from Google AdMob for the banner (see Advertising), the app contains no advertising or analytics SDK and shares nothing with third parties.')}</p>
              <p>{t('Installed from Google Play, the app is covered by Google\'s own privacy policy for the Play Store, and Google gives us aggregate statistics such as install counts and crash reports.')}</p>
              {/* 1.46 (2026-11-27): Bubble Supporter, the one-time purchase. */}
              <p>{t('Bubble Supporter is a one-time purchase through Google Play. Google handles the payment, and we never see card or payment details. Whether you bought it is kept on your phone and checked with Google Play.')}</p>
              {/* 1.47 (2026-11-30): the Supporter badge friends' apps show; profile and share cards since 2026-12-02. */}
              <p>{t('Since version 1.47, so your friends\' apps, your brawlzone.net profile, your share cards and the app\'s Supporter wall can show your Supporter badge, the app sends brawlzone.net your player tag, the status, cover brawler and theme you pick (if any) and a code that identifies the purchase. We store only a hash of that code. Turn off "Show my Supporter badge" in the app\'s settings and all of it is deleted.')}</p>
              <p>{t("Friend challenges you send or receive in the app, and the daily challenge puzzles you finish there, are sent with your player tag so your friends' apps can show them. Challenges are deleted after 30 days and puzzle results after 14.")}</p>
              {/* 2.2 (2026-12-16): Weekly Outdraft. */}
              <p>{t("The drafts you finish in the app's Weekly Outdraft (your brawlers and your points) are sent with your player tag too, so your friends' apps can show them and your place can be counted. They are deleted after five weeks.")}</p>
              {/* 1.53 (2026-12-14): every game kept for Supporters (lib/kept-games). */}
              <p>{t("For Bubble Supporters, the app also sends your in-game name, and brawlzone.net keeps every Ranked and trophy game from your battle log (public game data, including the other players' tags and names) so the app can show all of them on any phone with your purchase. After 45 days without the app, your log stops being read; the games already kept stay until you ask us to delete them.")}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Deleting your data')}
          subtitle={t('Nothing to delete on our side for most people.')}
        />
        <div className="card p-6">
          <div className="flex gap-4">
            <Trash2 className="size-6 shrink-0 text-brand" />
            <div className="space-y-3 text-sm leading-relaxed text-muted">
              <p>{t('What is on your device is yours to remove: clear the site\'s data in your browser, or uninstall the app. To have a player profile\'s saved stats deleted and the tag excluded from future sampling, email')}{' '}
                <a
                  href={lp(`mailto:${CONTACT_EMAIL}`)}
                  className="font-semibold text-foreground underline underline-offset-2"
                >
                  {CONTACT_EMAIL}
                </a>{' '}{t('with the tag. It is done within 30 days, usually much sooner.')}</p>
              <p>{t('Sampled battle data is kept only as long as the statistics need it and is then deleted or reduced to aggregates that describe no individual player.')}</p>
              <p>{t('BrawlZone is not directed at children and knowingly collects no personal information from anyone, of any age.')}</p>
            </div>
          </div>
        </div>
      </section>

      <section className="space-y-4">
        <SectionHeading
          title={t('Other people\'s servers')}
          subtitle={t('What your browser fetches from elsewhere.')}
        />
        <div className="card p-6 text-sm leading-relaxed text-muted">
          <p>{t('Most artwork comes from Supercell\'s Fan Kit and is served from this site itself. Map images and a few others come from Brawlify\'s CDN, and some from the Brawl Stars news feed, the community wiki and YouTube thumbnails. Loading those means your browser contacts those hosts directly, and they see the request the way any website you visit does. We do not send them anything about you.')}</p>
          <p className="mt-3">{t('The site and the app\'s panel are delivered through Cloudflare, which handles each request (including your IP address) in order to serve and protect it, under its own privacy policy. We do not log IP addresses ourselves.')}</p>
          <p className="mt-3">{t('BrawlZone is unofficial and not endorsed by Supercell. Game data comes from the official Brawl Stars API under their developer terms.')}</p>
        </div>
      </section>

      <section className="card p-6">
        <h2 className="font-bold">{t('Questions, or a change')}</h2>
        <p className="mt-2 text-sm leading-relaxed text-muted">{t('Email')}{' '}
          <a
            href={lp(`mailto:${CONTACT_EMAIL}`)}
            className="font-semibold text-foreground underline underline-offset-2"
          >
            {CONTACT_EMAIL}
          </a>{t('. If this page ever stops matching what the site actually does, that is a bug — say so and it will be fixed.')}</p>
        <p className="mt-2 text-xs text-muted">{t('Last updated: {date}', { date: new Intl.DateTimeFormat(requestLocale(), { dateStyle: 'long', timeZone: 'UTC' }).format(new Date(UPDATED)) })}</p>
      </section>
    </div>
  );
}
