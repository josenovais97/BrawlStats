import type { Metadata } from 'next';
import { Geist_Mono, Lilita_One, Nunito } from 'next/font/google';
import Script from 'next/script';

import { AdsenseLoader } from '@/components/ads/adsense-loader';
import { AdsterraBanner, AdsterraNative, AdsterraRail, AdsterraTop, SiteAds } from '@/components/ads/site-ads';
import { ScrollFx } from '@/components/scroll-fx';
import { GoogleAnalytics } from '@/components/analytics/google-analytics';
import { InstallPrompt } from '@/components/install-prompt';
import { PwaTelemetry } from '@/components/pwa-telemetry';
import { LanguageSuggest } from '@/components/i18n/language-suggest';
import { SiteFooter } from '@/components/site-footer';
import { GiveawayStrip } from '@/components/giveaway/giveaway-strip';
import { NavFeedback } from '@/components/feedback/nav-feedback';
import { SiteHeader } from '@/components/site-header';
import { SITE_NAME, SITE_URL } from '@/lib/site';

import './globals.css';

/**
 * Body face: Nunito, rounded like the game's own menu text (2026-10-30).
 * Geist read as a web app; the rounded terminals are most of what makes a
 * paragraph look like it belongs next to the game's lettering.
 */
const nunito = Nunito({ variable: '--font-body', subsets: ['latin'] });
const geistMono = Geist_Mono({ variable: '--font-geist-mono', subsets: ['latin'] });

/**
 * Display face for headings and the wordmark.
 *
 * Brawl Stars uses a heavy rounded display type; Lilita One is the closest
 * free match and is what gives the site its game feel.
 */
const lilita = Lilita_One({
  variable: '--font-display',
  weight: '400',
  subsets: ['latin'],
  // No metric-matched Arial fallback (2026-11-04): Lilita One has no Cyrillic,
  // and with Arial next in the stack every Russian heading came out in Arial.
  // Without it, Cyrillic falls through to Nunito, which the display rules ask
  // for at weight 900 (see `display` in globals.css).
  adjustFontFallback: false,
});

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  /*
   * Feed discovery, so a reader's client finds the daily report without being
   * told where it is. Declared once here rather than on /daily: a feed is a
   * property of the site, and browsers and readers look for it in the head of
   * whatever page they were handed.
   */
  alternates: {
    types: {
      'application/rss+xml': [{ url: '/daily/feed.xml', title: 'BrawlZone daily findings' }],
    },
  },
  title: {
    default: 'BrawlZone: Brawl Stars player, club and brawler stats',
    template: '%s · BrawlZone',
  },
  description:
    'Look up Brawl Stars players and clubs, browse the brawler database, track the event rotation and global leaderboards.',

  /**
   * Ownership proofs, rendered as verification meta tags.
   *
   * TikTok's is here as well as available over DNS, because their portal hands
   * you one `name=value` string and does not say which of its three methods it
   * belongs to. A meta tag costs one line in the head and satisfies the option
   * that needs it; if the property was set up for DNS instead, this is inert
   * rather than wrong.
   *
   * Needed for the Content Posting API, not for search: TikTok refuses to pull
   * an image from an unverified domain, and the daily card is pulled from this
   * one.
   */
  verification: {
    google: 'MiIdig1YXgfLeQWD89d1Kagjh5w1wiXivuByKgHHHsw',
    other: {
      'tiktok-developers-site-verification': '2Q9Db1uMxpbb3dle79qa327RdWOsuLf7',
      // Proves ownership of the site to Google AdSense (with public/ads.txt).
      'google-adsense-account': 'ca-pub-9381565116085110',
    },
  },

  /*
   * Site-wide social defaults, so a page that sets no `openGraph` of its own
   * still unfurls as this site rather than as a bare link. Individual pages
   * override the title and description; only the home page and player profiles
   * currently override the image.
   */
  openGraph: {
    type: 'website',
    siteName: SITE_NAME,
    locale: 'en_US',
  },
  twitter: {
    card: 'summary_large_image',
  },
};

export default function RootLayout({
  children,
}: Readonly<{ children: React.ReactNode }>) {
  return (
    /*
      The font variables have to land on <html>, not <body>. Tailwind's theme
      maps `--font-sans` to `--font-body` at `:root`, and a custom
      property that references an undefined variable computes to
      guaranteed-invalid and stays that way for every descendant. Which
      silently dropped both faces across the whole site.
    */
    <html
      lang="en"
      className={`${nunito.variable} ${geistMono.variable} ${lilita.variable}`}
    >
      <body className="antialiased">
        {/* Tap feedback: top bar, loading cards, haptics (2026-11-12). */}
        <NavFeedback />
        {/* overflow-x: clip here, not only on body (2026-10-30): body's value
            is handed to the viewport, and a phone still widened its layout
            viewport to fit anything wider -- 569px of page on a 412px screen,
            so the page zoomed out and every scroll animation ran early.
            `clip` makes no scroll container, so the sticky header still works. */}
        <div className="flex min-h-dvh flex-col overflow-x-clip">
          <SiteHeader />
          <GiveawayStrip />
          <LanguageSuggest />
          <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-8 sm:px-6 lg:px-8">
            {/* Site ads (2026-12-03), every page but the app's: a banner on top
                (320x50, 728x90 on wider screens), a 300x250 and a native block
                at the end, and a 160x600 on the right on wide screens. */}
            <AdsterraTop className="-mt-4 mb-4" />
            {children}
            <AdsterraBanner unit="rectangle" className="mt-10" />
            <AdsterraNative className="mt-10" />
          </main>
          <SiteFooter />
        </div>
        {/* Entrance animations, site-wide; never hides what is already on screen. */}
        <ScrollFx />
        <InstallPrompt />
        <PwaTelemetry />
        {/* Google AdSense, website only: never on the Bubble panel (see the component). */}
        <AdsenseLoader />
        {/* Infolinks + Adsterra and the ad message, never on the app's pages (see the component). */}
        <SiteAds />
        <AdsterraRail />
        {/* Google Analytics, for ad networks that read traffic from it (see the component). */}
        <GoogleAnalytics />

        {/*
          Umami, self-hosted on this project's own box. Replaces
          @vercel/analytics, which posted to an endpoint that stopped existing
          when the site left Vercel.

          Cookieless and storing no personal data, so it needs no consent
          banner. `defer` and afterInteractive keep it off the critical path --
          analytics should never be the reason a page renders late.

          Only in production: a dev server would otherwise file page views
          against the real site and quietly skew every number.

          The id is not a secret; it is visible in the served HTML by design.
          It lives in the `umami` database, which backup-db.sh dumps alongside
          the site data -- restoring only one of the two would leave this
          pointing at a website record that no longer exists.
        */}
        {process.env.NODE_ENV === 'production' ? (
          <Script
            src="https://analytics.brawlzone.net/script.js"
            data-website-id="09f04c04-b76c-41a0-927e-a6c88041a4e3"
            strategy="afterInteractive"
            defer
          />
        ) : null}
      </body>
    </html>
  );
}
