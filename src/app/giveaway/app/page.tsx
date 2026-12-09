import type { Metadata } from 'next';

import GiveawayPage, { generateMetadata as siteMetadata } from '@/app/giveaway/page';

/**
 * The giveaway inside the Bubble app (2026-12-09, owner: "include giveaways if
 * no giveaways at the moment, just show last giveaway and previous winners").
 *
 * The site's own page, whole, without the header and footer, as the app's
 * Daily page shows `/daily-challenge/app`: the running giveaway with its
 * entry form and draws, or after the last draw the winners and the earlier
 * giveaways. No ads (lib/site-ads APP_PAGES). Never indexed.
 */

export const revalidate = 300;

export function generateMetadata(): Metadata {
  return { ...siteMetadata(), alternates: undefined, robots: { index: false, follow: false } };
}

export default async function AppGiveawayPage() {
  return (
    <>
      {/* The site chrome, hidden for this route only (as on /daily-challenge/app). */}
      <style>{`
        body > div > header, body > div > footer, body > div:has(> main) > div { display: none !important; }
        body > div > main { padding: 12px 12px 28px !important; }
      `}</style>
      {await GiveawayPage()}
    </>
  );
}
