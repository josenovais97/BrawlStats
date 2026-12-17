'use client';

/**
 * Buff and nerf marks (2026-12-17): a small mark on the brawlers the latest
 * balance changes touched, in Meta, Draft and Builds, and one line on the
 * brawler sheet with what its Ranked win rate did since. From
 * /api/bubble/balance (lib/balance-marks), fetched once per panel and kept
 * for an hour, since it is the same for everyone.
 */
import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';

import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { BalanceMark } from '@/lib/balance-marks';

const STORED = 'brawlzone.bubble.balance';
const KEEP_MS = 3_600_000;

const Ctx = createContext<Record<number, BalanceMark>>({});

/** The copy this tab fetched in the last hour, if any. */
function readKept(): Record<number, BalanceMark> | null {
  try {
    const kept = JSON.parse(sessionStorage.getItem(STORED) ?? 'null') as { at: number; marks: Record<number, BalanceMark> } | null;
    return kept && Date.now() - kept.at < KEEP_MS ? kept.marks : null;
  } catch {
    return null;
  }
}

export function BalanceProvider({ children }: { children: ReactNode }) {
  const [marks, setMarks] = useState<Record<number, BalanceMark>>({});
  useEffect(() => {
    const controller = new AbortController();
    const load: Promise<Record<number, BalanceMark> | null> = readKept()
      ? Promise.resolve(readKept())
      : fetch('/api/bubble/balance', { signal: controller.signal })
          .then((r) => (r.ok ? r.json() : null))
          .then((body: { marks?: Record<number, BalanceMark> } | null) => {
            if (!body?.marks) return null;
            try {
              sessionStorage.setItem(STORED, JSON.stringify({ at: Date.now(), marks: body.marks }));
            } catch {
              // Storage full or off: the marks still show this time.
            }
            return body.marks;
          });
    load.then((m) => m && setMarks(m)).catch(() => {});
    return () => controller.abort();
  }, []);
  return <Ctx.Provider value={marks}>{children}</Ctx.Provider>;
}

export function useBalance(brawlerId: number): BalanceMark | undefined {
  return useContext(Ctx)[brawlerId];
}

const LOOK: Record<BalanceMark['kind'], { glyph: string; className: string }> = {
  buff: { glyph: '▲', className: 'bg-victory text-black' },
  nerf: { glyph: '▼', className: 'bg-defeat text-white' },
  mixed: { glyph: '▲▼', className: 'bg-amber-400 text-black' },
  change: { glyph: '●', className: 'bg-sky-400 text-black' },
};

function useBalanceWords() {
  const { t, lang } = usePanelI18n();
  const day = (iso: string) => {
    try {
      return new Intl.DateTimeFormat(lang, { day: 'numeric', month: 'short', timeZone: 'UTC' }).format(new Date(`${iso}T00:00:00Z`));
    } catch {
      return iso;
    }
  };
  return (mark: BalanceMark) => t(`balance.${mark.kind}`, { date: day(mark.date) });
}

/** The mark itself, in the bottom corner of a brawler's picture (the parent is `relative`). */
export function BalanceDot({ brawlerId }: { brawlerId: number }) {
  const mark = useBalance(brawlerId);
  const words = useBalanceWords();
  if (!mark) return null;
  const look = LOOK[mark.kind];
  return (
    <span
      className={`absolute -bottom-1 -start-1 inline-flex h-3 min-w-3 items-center justify-center rounded-full border border-black/70 px-0.5 text-[7px] font-black leading-none ${look.className}`}
      title={words(mark)}
      aria-label={words(mark)}
    >
      {look.glyph}
    </span>
  );
}

/** One line for the brawler sheet: what changed, when, and the win rate since. */
export function BalanceLine({ brawlerId }: { brawlerId: number }) {
  const mark = useBalance(brawlerId);
  const words = useBalanceWords();
  const { t } = usePanelI18n();
  if (!mark) return null;
  const look = LOOK[mark.kind];
  const points = mark.delta === null ? null : Math.round(mark.delta * 1000) / 10;
  return (
    <p className="mt-1 flex items-center gap-1.5 text-[11px] font-semibold">
      <span className={`inline-flex h-4 min-w-4 items-center justify-center rounded-full px-1 text-[8px] font-black ${look.className}`} aria-hidden>
        {look.glyph}
      </span>
      <span>{words(mark)}</span>
      {points !== null ? (
        <span className={points > 0 ? 'text-victory' : points < 0 ? 'text-defeat' : 'text-muted'}>
          · {t('balance.since', { n: `${points > 0 ? '+' : points < 0 ? '−' : '±'}${Math.abs(points).toFixed(1)}` })}
        </span>
      ) : null}
    </p>
  );
}
