import Image from 'next/image';

import { IosHidden } from '@/components/bubble/ios-hidden';
import { GooglePlayBadge } from '@/components/store-badges';
import { PLAY_LIVE, PLAY_TEST } from '@/lib/bubble-app';
import { requestLocale } from '@/lib/request-locale';
import { getT } from '@/lib/t';

const PLAY_URL = `${PLAY_TEST.listingUrl}&referrer=${encodeURIComponent('utm_source=brawlzone.net&utm_medium=rewards_card')}`;

/**
 * The Android app on /rewards (2026-12-11), right under the reward. The page
 * is the site's busiest way in for phones, and until now it named the app only
 * in the sheet after a claim. Told as what a reader of this page came for: the
 * app's alert for every new reward.
 */
export function RewardsAppCard() {
  if (!PLAY_LIVE) return null;
  const t = getT(requestLocale());
  return (
    <IosHidden>
      <aside className="card flex items-start gap-4 p-5 sm:items-center" aria-label={t('Free Android app')}>
        <Image src="/bubble/app-icon.png" alt="" width={64} height={64} className="size-14 shrink-0 rounded-2xl sm:size-16" />
        <div className="min-w-0 flex-1 space-y-3 sm:flex sm:items-center sm:justify-between sm:gap-6 sm:space-y-0">
          <div className="max-w-xl space-y-1">
            <h2 className="display text-xl leading-tight">{t('Get an alert for every new reward')}</h2>
            <p className="text-sm leading-relaxed text-muted">
              {t('BrawlZone Bubble is a free Android app. It tells you when a new reward is out, and shows the best picks for your map while you play.')}
            </p>
          </div>
          <a
            href={PLAY_URL}
            rel="noopener"
            data-umami-event="play_store"
            data-umami-event-from="rewards-card"
            aria-label={t('Get it on Google Play')}
            className="inline-block shrink-0 transition-transform hover:-translate-y-0.5"
          >
            <GooglePlayBadge className="h-12 w-auto" />
          </a>
        </div>
      </aside>
    </IosHidden>
  );
}
