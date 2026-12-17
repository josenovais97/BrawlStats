'use client';

/**
 * "Worth buying?" (2026-12-17): hypercharges and Buffies, by how much more
 * their owners win on the brawler than players without them, at power 11
 * and similar trophies (lib/upgrade-worth). A list in the Builds tab, and the
 * lines for one brawler on its sheet. From /api/bubble/worth, fetched once
 * per panel: the same for everyone.
 */
import Image from 'next/image';
import { useEffect, useState } from 'react';

import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { OwnedBrawler } from '@/lib/bubble-account';
import type { UiKey } from '@/lib/bubble-ui-en';
import type { Worth, WorthKind } from '@/lib/upgrade-worth';

export type WorthItem = Worth & { brawlerId: number; kind: WorthKind };

let load: Promise<WorthItem[]> | null = null;

/** Every comparable item, biggest gap first; null while loading. */
export function useWorth(): WorthItem[] | null {
  const [items, setItems] = useState<WorthItem[] | null>(null);
  useEffect(() => {
    load ??= fetch('/api/bubble/worth')
      .then((r) => (r.ok ? r.json() : { items: [] }))
      .then((body: { items?: WorthItem[] }) => body.items ?? [])
      .catch(() => {
        load = null;
        return [];
      });
    let live = true;
    load.then((list) => live && setItems(list)).catch(() => {});
    return () => {
      live = false;
    };
  }, []);
  return items;
}

export const WORTH_LABEL: Record<WorthKind, UiKey> = {
  hyperCharge: 'worth.hyperCharge',
  buffieGadget: 'worth.buffieGadget',
  buffieStarPower: 'worth.buffieStarPower',
  buffieHyperCharge: 'worth.buffieHyperCharge',
};

/** Whether this account has the item; undefined when its items are not known. */
export function ownsItem(owned: OwnedBrawler | null | undefined, kind: WorthKind): boolean | undefined {
  if (!owned) return undefined;
  if (kind === 'hyperCharge') return owned.hypercharge;
  if (!owned.buffies) return undefined;
  return kind === 'buffieGadget' ? owned.buffies.gadget : kind === 'buffieStarPower' ? owned.buffies.starPower : owned.buffies.hyperCharge;
}

const pct = (x: number) => (x * 100).toFixed(1);
const gap = (x: number) => `${x >= 0.0005 ? '+' : x <= -0.0005 ? '−' : '±'}${Math.abs(x * 100).toFixed(1)}`;

/** One item: what it is, the two win rates, the gap, and a tick when the account has it. */
export function WorthRow({
  item,
  owned,
  brawler,
  onPick,
}: {
  item: WorthItem;
  owned: OwnedBrawler | null | undefined;
  /** The brawler's face and name, in the Builds tab's list; absent on its own sheet. */
  brawler?: { name: string; imageUrl: string };
  onPick?: () => void;
}) {
  const { t } = usePanelI18n();
  const have = ownsItem(owned, item.kind);
  const body = (
    <>
      {brawler ? (
        <Image src={brawler.imageUrl} alt="" width={30} height={30} className="size-[30px] shrink-0 rounded-md bg-surface-2" loading="lazy" unoptimized />
      ) : null}
      <span className="min-w-0 flex-1">
        <span className="block truncate text-xs font-bold leading-tight">
          {brawler ? `${brawler.name} · ` : ''}
          {t(WORTH_LABEL[item.kind])}
        </span>
        <span className="block text-[10px] leading-tight text-muted">
          {t('worth.line', { a: pct(item.withRate), b: pct(item.withoutRate) })}
        </span>
      </span>
      {have !== undefined ? (
        <span
          className={`grid size-5 shrink-0 place-items-center rounded-full text-[11px] font-black ${have ? 'bg-victory text-black' : 'bg-surface-3 text-muted'}`}
          title={t(have ? 'build.have' : 'build.missing')}
          aria-label={t(have ? 'build.have' : 'build.missing')}
        >
          {have ? '✓' : '✗'}
        </span>
      ) : null}
      <span className={`w-11 shrink-0 text-end text-[13px] font-black tabular-nums ${item.delta > 0 ? 'text-victory' : item.delta < 0 ? 'text-defeat' : 'text-muted'}`}>
        {gap(item.delta)}
      </span>
    </>
  );
  return onPick ? (
    <button type="button" onClick={onPick} className="flex w-full items-center gap-2 px-1.5 py-1 text-start">
      {body}
    </button>
  ) : (
    <div className="flex items-center gap-2">{body}</div>
  );
}

/** The brawler sheet's block: this brawler's items, when any can be compared. */
export function WorthLines({ brawlerId, owned }: { brawlerId: number; owned: OwnedBrawler | null | undefined }) {
  const { t } = usePanelI18n();
  const items = useWorth()?.filter((i) => i.brawlerId === brawlerId) ?? [];
  if (items.length === 0) return null;
  return (
    <div>
      <p className="mb-1 text-[10px] font-bold uppercase tracking-wide text-muted">{t('worth.title')}</p>
      <div className="grid gap-1.5 rounded-xl bg-surface-2/50 p-2">
        {items.map((item) => (
          <WorthRow key={item.kind} item={item} owned={owned} />
        ))}
        <p className="pt-0.5 text-[10px] leading-relaxed text-muted">{t('worth.caveat')}</p>
      </div>
    </div>
  );
}
