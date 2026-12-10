'use client';

import Image from 'next/image';
import { useMemo, useState } from 'react';

import type { PickerEntry } from '@/lib/brawldle-data';
import { useT } from '@/components/i18n/use-t';

/**
 * The faces a guess is picked from (2026-12-10), for all three puzzles.
 *
 * It was a search box whose matches dropped down under it: a blank field to
 * somebody opening the page, and a keyboard over half a phone. Every brawler
 * is on screen now and one tap is a guess; typing only narrows the faces. The
 * grid runs sideways, so on a phone it takes no height and never competes with
 * the page (or the app's pull to refresh) for a vertical swipe.
 */
export function BrawlerPicker({
  picker,
  used,
  busy,
  first,
  onPick,
}: {
  picker: PickerEntry[];
  /** Slugs already guessed. */
  used: Set<string>;
  busy: boolean;
  /** A class whose brawlers come first (Classic's free clue). */
  first?: string | null;
  onPick: (entry: PickerEntry) => void;
}) {
  const t = useT();
  const [query, setQuery] = useState('');

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase();
    const open = picker.filter((b) => !used.has(b.slug) && (!q || b.name.toLowerCase().includes(q)));
    if (q) return [...open].sort((a, b) => Number(b.name.toLowerCase().startsWith(q)) - Number(a.name.toLowerCase().startsWith(q)));
    if (!first) return open;
    return [...open.filter((b) => b.className === first), ...open.filter((b) => b.className !== first)];
  }, [picker, used, query, first]);

  const pick = (entry: PickerEntry) => {
    if (busy) return;
    setQuery('');
    onPick(entry);
  };

  return (
    <div className="space-y-2">
      <input
        value={query}
        onChange={(e) => setQuery(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && query.trim() && shown[0]) pick(shown[0]);
        }}
        placeholder={t('Tap a face, or type a name')}
        aria-label={t('Guess a brawler')}
        autoComplete="off"
        enterKeyHint="go"
        className="w-full rounded-xl border border-border bg-surface-2 px-4 py-2.5 text-base outline-none placeholder:text-muted focus:border-brand"
      />
      {shown.length > 0 ? (
        <div
          className={`-mx-1 grid auto-cols-[3.75rem] grid-flow-col gap-1.5 overflow-x-auto overscroll-x-contain px-1 pb-2 ${
            shown.length > 12 ? 'grid-rows-3' : shown.length > 6 ? 'grid-rows-2' : 'grid-rows-1'
          } ${busy ? 'pointer-events-none opacity-50' : ''}`}
        >
          {shown.map((b) => (
            <button
              key={b.id}
              type="button"
              onClick={() => pick(b)}
              className="flex flex-col items-center gap-0.5 rounded-xl border-2 border-transparent bg-surface-2/70 p-1 hover:border-brand/60 active:border-brand"
            >
              {b.imageUrl ? (
                <Image src={b.imageUrl} alt="" width={44} height={44} className="size-11 rounded-lg" unoptimized />
              ) : (
                <span className="size-11 rounded-lg bg-surface" />
              )}
              <span className="w-full truncate text-center text-[10px] font-bold capitalize leading-tight">{b.name.toLowerCase()}</span>
            </button>
          ))}
        </div>
      ) : (
        <p className="px-1 text-sm text-muted">{t('No brawler with that name.')}</p>
      )}
    </div>
  );
}
