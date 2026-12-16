import Link from 'next/link';

import { PrizeArt } from '@/components/giveaway/prize-art';
import { GIVEAWAY_PUBLIC, hasClosed, prizeNames, prizesLeft } from '@/lib/giveaway';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { getT } from '@/lib/t';

/**
 * The giveaway, as a strip on the landing and rewards pages (2026-10-27):
 * the same violet stage as /giveaway, small. Renders nothing once it has
 * closed, so it never outlives its purpose.
 */
export function GiveawayBanner({ from }: { from: string }) {
  if (!GIVEAWAY_PUBLIC || hasClosed()) return null;
  const t = getT(requestLocale());
  const prizes = prizesLeft();
  return (
    <Link
      href={localePath(requestLocale(), '/giveaway')}
      data-umami-event="giveaway_banner"
      data-umami-event-from={from}
      className="reward-stage flex items-center gap-4 px-5 py-4 sm:gap-6 sm:px-8"
    >
      <span aria-hidden className="reward-rays" />
      <span className="shrink-0"><PrizeArt prizes={prizes} className="h-20 sm:h-28" /></span>
      <span className="min-w-0 flex-1">
        <span className="display text-game-stroke block text-xl leading-tight text-white sm:text-3xl">
          {t('Giveaway: win a free skin')}
        </span>
        <span className="mt-1 block text-sm text-white/80">
          {t('{skins}. New winners every week, free to enter.', { skins: prizeNames(prizes, t) })}
        </span>
      </span>
      <span className="btn-game hidden shrink-0 bg-[#3ddc63] px-5 py-3 text-lg text-[#0b2a14] [--btn-shadow:#1a7a33] sm:inline-flex">
        {t('Enter free')}
      </span>
    </Link>
  );
}
