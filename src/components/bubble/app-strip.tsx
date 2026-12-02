import Image from 'next/image';

import { IosHidden } from '@/components/bubble/ios-hidden';
import { GooglePlayBadge } from '@/components/store-badges';
import { PLAY_LIVE, PLAY_TEST } from '@/lib/bubble-app';
import { requestLocale } from '@/lib/request-locale';
import { getT } from '@/lib/t';

/**
 * The Android app, where the people it is for already are (2026-12-02).
 *
 * Until now only the home page, /rewards and /bubble linked to Google Play,
 * and between them they sent about five people a day. The Ranked list, the
 * tier list, the draft tool and the brawler pages are read by exactly the
 * players the bubble exists for -- someone checking picks or a build -- and
 * none of them mentioned it. One card per page, below the page's own answer,
 * never above it.
 *
 * The listing link carries a Play install referrer naming the page, so Play
 * Console can say which page an install came from; `play_store` in Umami
 * counts the taps the same way the home card's do.
 */
export function BubbleAppStrip({ from }: { from: string }) {
  if (!PLAY_LIVE) return null;
  const t = getT(requestLocale());
  const href = `${PLAY_TEST.listingUrl}&referrer=${encodeURIComponent(`utm_source=brawlzone.net&utm_medium=app_strip&utm_content=${from}`)}`;
  return (
    <IosHidden>
      <aside className="card flex items-center gap-4 overflow-hidden p-4 sm:p-5" aria-label={t('Free Android app')}>
        <Image
          src="/bubble/over-game.jpg"
          alt=""
          width={2048}
          height={912}
          className="hidden w-44 shrink-0 rounded-lg border border-border md:block"
          loading="lazy"
        />
        <div className="min-w-0 flex-1 space-y-1.5">
          <p className="text-xs font-bold uppercase tracking-wide text-brand">{t('Free Android app')}</p>
          <p className="display text-lg leading-tight sm:text-xl">{t('Check this mid-draft, without leaving the game')}</p>
          <p className="text-sm leading-relaxed text-muted">
            {t("BrawlZone Bubble is a free Android app that floats over Brawl Stars with the tier list at your rank, counters and every brawler's build. Tap it during the draft.")}
          </p>
          <a
            href={href}
            rel="noopener"
            data-umami-event="play_store"
            data-umami-event-from={`strip-${from}`}
            aria-label={t('Get it on Google Play')}
            className="inline-block pt-1 transition-transform hover:-translate-y-0.5"
          >
            <GooglePlayBadge className="h-12 w-auto" />
          </a>
        </div>
      </aside>
    </IosHidden>
  );
}
