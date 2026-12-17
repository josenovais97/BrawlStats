import type { Metadata } from 'next';

import { BalanceProvider } from '@/components/bubble/panel-balance';
import type { DraftBrawler } from '@/components/bubble/panel-draft';
import { PanelBuildsPage } from '@/components/bubble/panel-builds-page';
import { PanelI18nProvider, PanelRoot } from '@/components/bubble/panel-i18n';
import type { PanelEntry, PanelMode } from '@/components/bubble/panel-tiers';
import { brawlerIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { titleCase } from '@/lib/format';
import { getBrawlerStatsForWindow, getSkillEdge, scoreBrawlers } from '@/lib/stats';
import type { BABrawler } from '@/types/brawlapi';

/**
 * Every brawler's build, for the Bubble app's Builds tab (1.47).
 *
 * Under `/bubble/panel` so it inherits everything that route already has: no
 * ad code (components/ads/adsense-loader), the panel's languages and themes,
 * and the app's WebView treating it as its own. One cached URL for every
 * player: the account, the language and the theme are applied in the
 * browser, exactly as on the panel. Each build is fetched on tap from
 * `/api/v1/brawler-build`, never shipped with the page.
 */
export const revalidate = 600;

/** The same window as the panel's tier list, so the tier letters agree. */
const WINDOW_DAYS = 7;

export const metadata: Metadata = {
  title: 'Builds',
  robots: { index: false, follow: false },
};

export default async function BubbleBuildsPage() {
  const [rows, edges, brawlerMeta] = await Promise.all([
    getBrawlerStatsForWindow(WINDOW_DAYS, undefined, 'ranked').catch(() => []),
    getSkillEdge('ranked').catch(() => undefined),
    getBrawlerArtMap().catch(() => new Map<number, BABrawler>()),
  ]);

  const entries: PanelEntry[] = scoreBrawlers(rows, 'ranked', edges)
    .filter((entry) => entry.tier !== null)
    .map((entry) => ({
      brawlerId: entry.brawlerId,
      brawlerName: entry.brawlerName,
      metaScore: entry.metaScore,
      tier: entry.tier!,
      imageUrl: brawlerMeta.get(entry.brawlerId)?.imageUrl ?? brawlerIconUrl(entry.brawlerId),
    }));
  // The combined Ranked list only: tier letters on the grid and the sheet.
  // No maps, so the sheet leaves out "best maps" here; everything else on it
  // (buy first, most owned, counters, strong against, best with) is fetched.
  const modes: PanelMode[] = [{ key: null, label: 'All', icon: null, entries, maps: [] }];

  const roster: DraftBrawler[] = [...brawlerMeta.values()].map((b) => ({
    brawlerId: b.id,
    brawlerName: titleCase(b.name),
    imageUrl: b.imageUrl ?? brawlerIconUrl(b.id),
    cls: b.class?.name || undefined,
  }));

  return (
    <>
      {/* The site chrome is hidden for this route, as on the panel (see there). */}
      <style>{`
        body > div > header, body > div > footer { display: none !important; }
        body > div > main { padding: 0 !important; max-width: none !important; }
      `}</style>
      <PanelI18nProvider><BalanceProvider>
        <PanelRoot>
          <PanelBuildsPage modes={modes} roster={roster} />
        </PanelRoot>
      </BalanceProvider></PanelI18nProvider>
    </>
  );
}
