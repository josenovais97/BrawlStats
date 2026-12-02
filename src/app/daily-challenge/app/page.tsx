import type { Metadata } from 'next';

import DailyChallengePage, { metadata as siteMetadata } from '@/app/daily-challenge/page';

/**
 * The daily challenge inside the Bubble app (2026-12-02, owner: "daily
 * Brawldle in the app, with a streak and friends' scores in Feed").
 *
 * The site's own page, whole, without the header and footer, as the app's
 * Profile tab shows `/player/<tag>/app`. The board tells the app about each
 * finished puzzle (DailyHub, window.BrawlZoneTab.solved), which sends it on
 * for the squad feed. Never indexed: it is a copy of /daily-challenge.
 */

export const revalidate = 3600;

export const metadata: Metadata = {
  ...siteMetadata,
  alternates: undefined,
  robots: { index: false, follow: false },
};

export default async function AppDailyChallengePage() {
  return (
    <>
      {/* The site chrome, hidden for this route only (as on /player/<tag>/app). */}
      <style>{`
        body > div > header, body > div > footer, body > div:has(> main) > div { display: none !important; }
        body > div > main { padding: 12px 12px 28px !important; }
      `}</style>
      {await DailyChallengePage()}
    </>
  );
}
