'use client';

import Image from 'next/image';
import Link from 'next/link';
import { useEffect, useState } from 'react';

import { useLp } from '@/components/i18n/use-lp';
import { useT } from '@/components/i18n/use-t';
import { CODE_KEY, GIVEAWAY_PUBLIC, isCode, isOpen } from '@/lib/giveaway';

/**
 * The daily challenge's giveaway point (2026-12-10, owner: "can we add more
 * ways to get tickets?"): one a day for finishing any of the three puzzles.
 *
 * Someone who has entered (their code is in this browser) gets it by itself
 * when a puzzle is finished, or on the next visit that day if they entered
 * afterwards; anyone else is told the giveaway is there. The server keeps the
 * one-a-day rule, so asking twice does nothing.
 */
export function GiveawayTicket({ date, finished }: { date: string; finished: boolean }) {
  const t = useT();
  const lp = useLp();
  const [code, setCode] = useState<string | null | undefined>(undefined);
  const [claimed, setClaimed] = useState<string | null>(null);

  useEffect(() => {
    let mine: string | null = null;
    try {
      mine = localStorage.getItem(CODE_KEY);
    } catch {
      // Storage blocked: shown as someone who has not entered.
    }
    // eslint-disable-next-line react-hooks/set-state-in-effect -- the code is only readable in the browser
    setCode(isCode(mine) ? mine : null);
  }, []);

  useEffect(() => {
    if (!code || !finished || claimed === date) return;
    let off = false;
    fetch('/api/giveaway/daily', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ code }),
    })
      .then((r) => r.json())
      .then((d: { result?: string }) => {
        if (off) return;
        // An earlier giveaway's code: they have not entered this one.
        if (d.result === 'no') setCode(null);
        else setClaimed(date);
        if (d.result === 'added') window.umami?.track('giveaway_daily_point');
      })
      .catch(() => {});
    return () => {
      off = true;
    };
  }, [code, finished, claimed, date]);

  if (code === undefined || !GIVEAWAY_PUBLIC || !isOpen()) return null;
  const app = 'BrawlZoneTab' in window;
  const href = lp(app ? '/giveaway/app?app=bubble' : '/giveaway');
  const look = {
    'data-umami-event': 'giveaway_banner',
    'data-umami-event-from': 'daily',
    className: 'card flex w-full items-center gap-3 px-4 py-3 text-left text-sm hover:border-brand/60',
  };
  const inside = (
    <>
      <Image src="/rewards/gift.png" alt="" width={36} height={36} className="size-9 shrink-0" unoptimized />
      <span className="min-w-0 flex-1 font-semibold">
        {!code
          ? t('Win a free Brawl Stars skin: enter the giveaway, then every day you finish a puzzle is +1 point.')
          : claimed === date
            ? t('+1 giveaway point for today. Come back tomorrow for another one.')
            : t('Finish one puzzle today for +1 giveaway point.')}
      </span>
      <span className="shrink-0 font-bold text-brand">{code ? t('My points') : t('Enter free')}</span>
    </>
  );
  // Not a link in the app: up to 1.51 it stops every link it does not know, and
  // it does not know this one, so the card did nothing (2026-12-11).
  return app ? (
    <button type="button" onClick={() => window.location.assign(href)} {...look}>
      {inside}
    </button>
  ) : (
    <Link href={href} {...look}>
      {inside}
    </Link>
  );
}
