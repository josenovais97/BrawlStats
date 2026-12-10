import { Download, Play, Trophy } from 'lucide-react';

import { BRAWL_PASS_ART, GIVEAWAY, PAST_GIVEAWAYS } from '@/lib/giveaway';
import type { GiveawayDraw } from '@/lib/giveaway-result';
import { DATE_LOCALE } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { getT } from '@/lib/t';

/**
 * The skins giveaway's winners, draw by draw (2026-12-04), as the rules
 * promise: who won, the replay, the random number and the list each draw used.
 * Written by deploy/bin/brawlzone-giveaway-draw minutes after each draw.
 */
export function GiveawayWinners({ draws }: { draws: GiveawayDraw[] }) {
  const locale = requestLocale();
  const t = getT(locale);
  if (!draws.length) return null;
  const day = (iso: string) => new Date(iso).toLocaleDateString(DATE_LOCALE[locale], { day: 'numeric', month: 'long', timeZone: 'UTC' });
  return (
    <section className="space-y-4">
      <h2 className="display text-2xl">{t('Winners so far')}</h2>
      <ol className="space-y-3">
        {[...draws].reverse().map((d) => (
          <li key={d.draw} className="rounded-2xl bg-surface p-4 sm:p-5">
            <p className="text-sm font-semibold text-muted">{day(d.drawAt)}{d.prize ? ` · ${d.prize}` : ''}</p>
            <ul className="mt-2 flex flex-wrap gap-x-6 gap-y-2">
              {d.winners.map((w, i) => (
                <li key={i} className="flex min-w-0 items-center gap-2">
                  <Trophy aria-hidden className="size-5 shrink-0 text-brand" />
                  <span className="display truncate text-xl">{w.name || '???'}</span>
                  {w.tag ? <span className="text-sm text-muted">{w.tag}</span> : null}
                </li>
              ))}
            </ul>
            <p className="mt-3 flex flex-wrap gap-x-5 gap-y-2 text-sm font-semibold">
              {d.video ? (
                <a href={d.video} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1.5 text-brand hover:underline">
                  <Play aria-hidden className="size-4 fill-current" />
                  {t('Watch the draw')}
                </a>
              ) : null}
              <a href={`https://api.drand.sh/public/${d.round}`} target="_blank" rel="noopener noreferrer" className="text-brand hover:underline">
                {t('See the random number')}
              </a>
              <a href={`/social/giveaway/${GIVEAWAY.id}.json`} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1.5 text-brand hover:underline">
                <Download aria-hidden className="size-4" />
                {t('Download the list')}
              </a>
            </p>
          </li>
        ))}
      </ol>
    </section>
  );
}

/**
 * Giveaways that are over (2026-12-09): the prize, the day and who won, with
 * the replay. Under the running one's winners, and the whole story once
 * nothing is running.
 */
export function PastGiveaways() {
  const locale = requestLocale();
  const t = getT(locale);
  if (!PAST_GIVEAWAYS.length) return null;
  const day = (iso: string) => new Date(iso).toLocaleDateString(DATE_LOCALE[locale], { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });
  return (
    <section className="space-y-4">
      <h2 className="display text-2xl">{t('Earlier giveaways')}</h2>
      <ol className="space-y-3">
        {PAST_GIVEAWAYS.map((g) => (
          <li key={g.id} className="flex items-center gap-4 rounded-2xl bg-surface p-4 sm:p-5">
            {g.prize === 'Brawl Pass' ? (
              // eslint-disable-next-line @next/next/no-img-element -- the Fan Kit's ticket, small
              <img src={BRAWL_PASS_ART} alt="" width={72} height={72} className="size-16 shrink-0 object-contain" />
            ) : null}
            <div className="min-w-0">
              <p className="text-sm font-semibold text-muted">{day(g.endedAt)}</p>
              {g.winners.map((name) => (
                <p key={name} className="display mt-1 flex items-center gap-2 text-xl">
                  <Trophy aria-hidden className="size-5 shrink-0 text-brand" />
                  <span className="truncate">{g.prize === 'Brawl Pass' ? t('{name} won the Brawl Pass!', { name }) : name}</span>
                </p>
              ))}
              {g.video ? (
                <a href={g.video} target="_blank" rel="noopener noreferrer" className="mt-2 inline-flex items-center gap-1.5 text-sm font-semibold text-brand hover:underline">
                  <Play aria-hidden className="size-4 fill-current" />
                  {t('Watch the draw')}
                </a>
              ) : null}
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}
