import type { Metadata } from 'next';

import PlayerPage, { generateMetadata as profileMetadata } from '@/app/player/[tag]/page';

/**
 * The profile inside the Bubble app (1.47, owner: "a tab called profile where
 * you display all the info we have on the profile page ... so people who have
 * the app don't require the site version").
 *
 * The site's own profile, whole, with the site's header and footer hidden, so
 * the app tab and brawlzone.net can never drift apart: every section added to
 * the profile appears in the app the day it ships, with no app update.
 *
 * Under `/player/` on purpose. Every guard against expensive per-tag pages
 * already covers that prefix in every language (lib/hot-path-limit, the
 * proxy's crawl policy, Caddy's browserless rule, the Cloudflare challenge and
 * cache bypass), and robots.txt disallows it. A new top-level path would have
 * needed each of those added by hand.
 *
 * The site's ad script still loads on this address in a browser; inside the
 * app the WebView refuses Google's ad hosts (HomeActivity's web tabs), so the
 * app shows no web ads, as the Play listing and AdSense's rules both require.
 */
interface PageProps {
  params: Promise<{ tag: string }>;
}

export async function generateMetadata(props: PageProps): Promise<Metadata> {
  const base = await profileMetadata(props);
  // Never a second copy of the profile in an index, and no canonical
  // pointing a crawler from here to there.
  return { ...base, alternates: undefined, robots: { index: false, follow: false } };
}

export default async function AppProfilePage(props: PageProps) {
  return (
    <>
      {/* The site chrome, hidden for this route only (as on /bubble/panel):
          header, footer, and the strips between them (giveaway, language). */}
      <style>{`
        body > div > header, body > div > footer, body > div:has(> main) > div { display: none !important; }
        body > div > main { padding: 12px 12px 28px !important; }
      `}</style>
      {await PlayerPage(props)}
    </>
  );
}
