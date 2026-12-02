'use client';

import { Search } from 'lucide-react';
import Image from 'next/image';
import { useMemo, useState } from 'react';

import { BuildCard, useBuildCard, type BuildBrawler } from '@/components/bubble/panel-build';
import type { DraftBrawler } from '@/components/bubble/panel-draft';
import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { PanelMode } from '@/components/bubble/panel-tiers';
import { useBubbleAccount } from '@/components/bubble/use-bubble-account';
import { panelTrack } from '@/lib/panel-telemetry';
import { TIER_COLOR } from '@/lib/tiers';
import type { Tier } from '@/types/stats';

type BuildsEntry = BuildBrawler & { localName: string; tier?: Tier; metaScore?: number | null };

/**
 * The Builds tab (2026-12-02, owner: "users can check best builds in the
 * bubble, so they do not need to close the brawl stars app to see which
 * things to buy").
 *
 * The build sheet already existed, but only behind a tap on a brawler in the
 * Meta or Team comp lists, which nobody looking for "what do I buy for Piper"
 * would think to do. Here it is every brawler, A to Z in the panel's language,
 * with search and a "Mine" switch, and the sheet opens on what to buy.
 *
 * Also the whole of the app's Builds tab (`/bubble/panel/builds`), where the
 * window is a phone held upright rather than a landscape strip: the grid fills
 * whatever width it gets instead of a fixed eight columns.
 */
export function PanelBuilds({
  modes,
  roster,
  standalone = false,
}: {
  modes: PanelMode[];
  roster: DraftBrawler[];
  /** The app's Builds page: no Counters tab beside it to send a reader to. */
  standalone?: boolean;
}) {
  const { t, name, lang } = usePanelI18n();
  const account = useBubbleAccount();
  const [query, setQuery] = useState('');
  const [mine, setMine] = useState(false);
  const { open, build, cardRef, toggle, close } = useBuildCard<BuildsEntry>();

  const all = useMemo(() => {
    const meta = new Map((modes.find((m) => m.key === null)?.entries ?? []).map((e) => [e.brawlerId, e]));
    return roster
      .map((b) => ({
        ...b,
        localName: name(b.brawlerName),
        tier: meta.get(b.brawlerId)?.tier,
        metaScore: meta.get(b.brawlerId)?.metaScore ?? null,
      }))
      .sort((a, b) => a.localName.localeCompare(b.localName, lang));
  }, [modes, roster, name, lang]);

  // "Mine" only once the account's brawlers are known; without a tag it would
  // be a switch that empties the grid.
  const canFilterMine = Boolean(account.owned && account.owned.size > 0);

  const shown = useMemo(() => {
    const q = query.trim().toLocaleLowerCase(lang);
    return all.filter((b) => {
      if (mine && canFilterMine && !account.owned?.has(b.brawlerId)) return false;
      if (!q) return true;
      return b.localName.toLocaleLowerCase(lang).includes(q) || b.brawlerName.toLowerCase().includes(q);
    });
  }, [all, query, mine, canFilterMine, account.owned, lang]);

  const choose = (entry: BuildsEntry) => {
    if (open?.brawlerId !== entry.brawlerId) panelTrack('panel_build', { brawler: entry.brawlerName });
    toggle(entry);
  };

  return (
    <div className="space-y-2">
      <p className="px-2 text-[11px] leading-snug text-muted">{t('chooser.builds')}</p>

      <div className="bz-panel space-y-1.5 p-1.5">
        <div className="flex items-center gap-1.5">
          <label className="flex min-w-0 flex-1 items-center gap-1.5 rounded-lg bg-surface-2/70 px-2 py-1">
            <Search className="size-3.5 shrink-0 text-muted" aria-hidden />
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={t('builds.search')}
              aria-label={t('builds.search')}
              className="w-full min-w-0 bg-transparent text-[12px] outline-none placeholder:text-muted"
            />
          </label>
          {canFilterMine ? (
            <div className="flex shrink-0 gap-1" role="group">
              <button
                type="button"
                onClick={() => setMine(false)}
                aria-pressed={!mine}
                className={`px-2 py-1 text-[11px] leading-tight ${!mine ? 'bz-chip-on' : 'bz-chip'}`}
              >
                {t('builds.all')}
              </button>
              <button
                type="button"
                onClick={() => setMine(true)}
                aria-pressed={mine}
                className={`px-2 py-1 text-[11px] leading-tight ${mine ? 'bz-chip-on' : 'bz-chip'}`}
              >
                {t('builds.mine')}
              </button>
            </div>
          ) : null}
        </div>

        {shown.length === 0 ? (
          <p className="px-1 py-3 text-center text-[11px] text-muted">{t('builds.none')}</p>
        ) : (
          <ul className="grid grid-cols-[repeat(auto-fill,minmax(3.25rem,1fr))] gap-1">
            {shown.map((b) => {
              const on = b.brawlerId === open?.brawlerId;
              return (
                <li key={b.brawlerId}>
                  <button
                    type="button"
                    onClick={() => choose(b)}
                    aria-pressed={on}
                    title={b.localName}
                    className={`flex w-full flex-col items-center gap-0.5 rounded-md p-0.5 ${on ? 'bg-brand/25 ring-2 ring-brand' : ''}`}
                  >
                    <span className="relative block w-full">
                      <Image
                        src={b.imageUrl}
                        alt=""
                        width={48}
                        height={48}
                        className="aspect-square w-full rounded bg-surface-2"
                        loading="lazy"
                        unoptimized
                      />
                      {b.tier ? (
                        <span
                          aria-hidden
                          className="display absolute -right-0.5 -top-0.5 grid size-3.5 place-items-center rounded-[4px] border border-ink text-[8px] leading-none text-white"
                          style={{ background: TIER_COLOR[b.tier] }}
                        >
                          {b.tier}
                        </span>
                      ) : null}
                    </span>
                    <span className="w-full truncate text-center text-[9px] font-bold leading-none">{b.localName}</span>
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>

      {open ? (
        <BuildCard
          ref={cardRef}
          entry={open}
          build={build}
          modes={modes}
          buildFirst
          counterButton={!standalone}
          onPickBrawler={(id) => {
            const next = all.find((b) => b.brawlerId === id);
            if (next) toggle(next);
          }}
          onClose={close}
        />
      ) : null}
    </div>
  );
}
