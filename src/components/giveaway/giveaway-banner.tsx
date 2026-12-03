import Link from 'next/link';

import { GIVEAWAY, GIVEAWAY_PUBLIC, PRIZE_ART, PRIZE_COUNT, hasClosed } from '@/lib/giveaway';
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
  return (
    <Link
      href={localePath(requestLocale(), '/giveaway')}
      data-umami-event="giveaway_banner"
      data-umami-event-from={from}
      className="reward-stage flex items-center gap-4 px-5 py-4 sm:gap-6 sm:px-8"
    >
      <span aria-hidden className="reward-rays" />
      {/* eslint-disable-next-line @next/next/no-img-element -- a small pre-compressed Fan Kit picture */}
      <img src={PRIZE_ART} alt={GIVEAWAY.prize} width={198} height={300} className="reward-float h-20 w-auto shrink-0 sm:h-28" />
      <span className="min-w-0 flex-1">
        <span className="display text-game-stroke block text-xl leading-tight text-white sm:text-3xl">
          {t('Giveaway: win the Whale Watch Nita skin')}
        </span>
        <span className="mt-1 block text-sm text-white/80">
          {t('{n} skins, 2 winners every week until New Year. Free to enter.', { n: PRIZE_COUNT })}
        </span>
      </span>
      <span className="btn-game hidden shrink-0 bg-[#3ddc63] px-5 py-3 text-lg text-[#0b2a14] [--btn-shadow:#1a7a33] sm:inline-flex">
        {t('Enter free')}
      </span>
    </Link>
  );
}
