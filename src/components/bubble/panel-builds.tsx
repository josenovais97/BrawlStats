'use client';

import { BalanceDot } from '@/components/bubble/panel-balance';
import { Search } from 'lucide-react';
import Image from 'next/image';
import { useEffect, useMemo, useState } from 'react';

import { BuildCard, useBuildCard, type BuildBrawler } from '@/components/bubble/panel-build';
import type { DraftBrawler } from '@/components/bubble/panel-draft';
import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { PanelMode } from '@/components/bubble/panel-tiers';
import { PanelPlan } from '@/components/bubble/panel-plan';
import { ownsItem, useWorth, WorthRow } from '@/components/bubble/panel-worth';
import { useBubbleAccount } from '@/components/bubble/use-bubble-account';
import { panelTrack } from '@/lib/panel-telemetry';
import { TIER_COLOR } from '@/lib/tiers';
import type { Tier } from '@/types/stats';

type BuildsEntry = BuildBrawler & { localName: string; tier?: Tier; metaScore?: number | null; cls?: string };

/*
 * The classes as the game names them (BrawlAPI's English class names), each
 * with its label key, in the game's own order (2026-12-09, owner: "builds
 * could be better design like filter brawlers by tier list or by class").
 */
const CLASSES = [
  ['Damage Dealer', 'class.damage'],
  ['Tank', 'class.tank'],
  ['Assassin', 'class.assassin'],
  ['Marksman', 'class.marksman'],
  ['Artillery', 'class.artillery'],
  ['Controller', 'class.controller'],
  ['Support', 'class.support'],
] as const;
const TIERS: Tier[] = ['S', 'A', 'B', 'C', 'D', 'E', 'F'];
/** 2026-12-17: 'worth', the hypercharges and Buffies list (panel-worth). */
type View = 'tier' | 'az' | 'worth' | 'plan';
const VIEW_KEY = 'brawlzone-builds-view';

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
  const [cls, setCls] = useState<string | null>(null);
  // The tier list first: "what is good, then what do I buy" is the usual question.
  const [view, setView] = useState<View>('tier');
  useEffect(() => {
    const kept = localStorage.getItem(VIEW_KEY);
    // eslint-disable-next-line react-hooks/set-state-in-effect -- one-shot read of browser storage
    if (kept === 'az' || kept === 'worth' || kept === 'plan') setView(kept);
  }, []);
  const pickView = (v: View) => {
    setView(v);
    try {
      localStorage.setItem(VIEW_KEY, v);
    } catch {
      /* Private window: the choice is not kept. */
    }
    panelTrack('panel_builds_view', { view: v });
  };
  const { open, build, cardRef, toggle, close } = useBuildCard<BuildsEntry>();

  const all = useMemo(() => {
    const meta = new Map((modes.find((m) => m.key === null)?.entries ?? []).map((e) => [e.brawlerId, e]));
    return roster
      .map((b) => ({
        ...b,
        cls: b.cls,
        localName: name(b.brawlerName),
        tier: meta.get(b.brawlerId)?.tier,
        metaScore: meta.get(b.brawlerId)?.metaScore ?? null,
      }))
      .sort((a, b) => a.localName.localeCompare(b.localName, lang));
  }, [modes, roster, name, lang]);

  const byIdAll = useMemo(() => new Map(all.map((b) => [b.brawlerId, b])), [all]);

  // App 2.5: a brawler tapped on the app's Home opens its build here.
  useEffect(() => {
    if (!standalone) return;
    const w = window as unknown as { __bzOpenBuild?: (id: number) => void };
    w.__bzOpenBuild = (id) => {
      const b = byIdAll.get(id);
      if (b && open?.brawlerId !== id) toggle(b);
    };
    return () => {
      delete w.__bzOpenBuild;
    };
  });

  // "Mine" only once the account's brawlers are known; without a tag it would
  // be a switch that empties the grid.
  const canFilterMine = Boolean(account.owned && account.owned.size > 0);
  // Only the classes the roster really has (an unknown class never makes a chip).
  const classes = useMemo(() => CLASSES.filter(([c]) => all.some((b) => b.cls === c)), [all]);

  const shown = useMemo(() => {
    const q = query.trim().toLocaleLowerCase(lang);
    return all.filter((b) => {
      if (mine && canFilterMine && !account.owned?.has(b.brawlerId)) return false;
      if (cls && b.cls !== cls) return false;
      if (!q) return true;
      return b.localName.toLocaleLowerCase(lang).includes(q) || b.brawlerName.toLowerCase().includes(q);
    });
  }, [all, query, mine, cls, canFilterMine, account.owned, lang]);

  // The tier list: one row per tier, strongest first inside it; brawlers
  // without a tier yet (too few games, or brand new) last.
  const rows = useMemo(() => {
    if (view !== 'tier') return [];
    const byScore = (a: BuildsEntry, b: BuildsEntry) => (b.metaScore ?? -1) - (a.metaScore ?? -1) || a.localName.localeCompare(b.localName, lang);
    const out: { tier: Tier | null; list: BuildsEntry[] }[] = TIERS.map((tier) => ({ tier, list: shown.filter((b) => b.tier === tier).sort(byScore) }));
    out.push({ tier: null, list: shown.filter((b) => !b.tier) });
    return out.filter((r) => r.list.length > 0);
  }, [view, shown, lang]);

  // "Worth buying?": the items of the brawlers shown; with Mine on, only what
  // this account could still buy on a brawler it has at power 11.
  const worth = useWorth();
  const worthRows = useMemo(() => {
    if (view !== 'worth' || !worth) return [];
    const byId = new Map(shown.map((b) => [b.brawlerId, b]));
    return worth.flatMap((item) => {
      const b = byId.get(item.brawlerId);
      if (!b) return [];
      if (mine && canFilterMine) {
        const o = account.owned?.get(item.brawlerId);
        if (!o || o.power < 11 || ownsItem(o, item.kind) === true) return [];
      }
      return [{ item, b }];
    });
  }, [view, worth, shown, mine, canFilterMine, account.owned]);

  const choose = (entry: BuildsEntry) => {
    if (open?.brawlerId !== entry.brawlerId) panelTrack('panel_build', { brawler: entry.brawlerName });
    toggle(entry);
  };

  const size = standalone ? 'minmax(3.6rem,1fr)' : 'minmax(3.25rem,1fr)';
  const tile = (b: BuildsEntry, badge: boolean) => {
    const on = b.brawlerId === open?.brawlerId;
    const owned = canFilterMine && !mine && account.owned?.has(b.brawlerId);
    return (
      <li key={b.brawlerId}>
        <button
          type="button"
          onClick={() => choose(b)}
          aria-pressed={on}
          title={b.localName}
          className={`flex w-full flex-col items-center gap-0.5 rounded-lg p-0.5 transition-transform active:scale-95 ${on ? 'bg-brand/25 ring-2 ring-brand' : ''}`}
        >
          <span className="relative block w-full">
            <Image
              src={b.imageUrl}
              alt=""
              width={56}
              height={56}
              className={`aspect-square w-full rounded-md bg-surface-2 ${canFilterMine && !mine && !owned ? 'opacity-45 grayscale-[60%]' : ''}`}
              loading="lazy"
              unoptimized
            />
            <BalanceDot brawlerId={b.brawlerId} />
            {badge && b.tier ? (
              <span
                aria-hidden
                className="display absolute -right-0.5 -top-0.5 grid size-4 place-items-center rounded-[5px] border border-ink text-[9px] leading-none text-white"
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
  };

  const chip = (label: string, on: boolean, onClick: () => void) => (
    <button
      key={label}
      type="button"
      onClick={onClick}
      aria-pressed={on}
      className={`shrink-0 whitespace-nowrap px-2.5 py-1 text-[11px] leading-tight ${on ? 'bz-chip-on' : 'bz-chip'}`}
    >
      {label}
    </button>
  );

  return (
    <div className="space-y-2">
      {standalone ? null : <p className="px-2 text-[11px] leading-snug text-muted">{t('chooser.builds')}</p>}

      <div className="bz-panel space-y-2 p-2">
        <div className="flex items-center gap-1.5">
          <label className="flex min-w-0 flex-1 items-center gap-1.5 rounded-lg bg-surface-2/70 px-2 py-1.5">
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
          <div className="flex shrink-0 overflow-hidden rounded-lg bg-surface-2/70 p-0.5" role="group">
            {(['tier', 'az', 'worth', 'plan'] as const).map((v) => (
              <button
                key={v}
                type="button"
                onClick={() => pickView(v)}
                aria-pressed={view === v}
                className={`rounded-md px-2.5 py-1 text-[11px] font-bold leading-tight ${view === v ? 'bg-brand text-brand-ink' : 'text-muted'}`}
              >
                {t(v === 'tier' ? 'builds.byTier' : v === 'az' ? 'builds.az' : v === 'worth' ? 'builds.worth' : 'builds.plan')}
              </button>
            ))}
          </div>
        </div>

        {view === 'plan' ? null : (
          <div className="-mx-2 flex gap-1 overflow-x-auto px-2 pb-0.5 [scrollbar-width:none]" role="group">
            {canFilterMine ? chip(`★ ${t('builds.mine')}`, mine, () => setMine((m) => !m)) : null}
            {canFilterMine ? <span aria-hidden className="mx-0.5 w-px shrink-0 self-stretch bg-white/15" /> : null}
            {chip(t('builds.all'), cls === null, () => setCls(null))}
            {classes.map(([c, key]) => chip(t(key), cls === c, () => setCls(cls === c ? null : c)))}
          </div>
        )}

        {view === 'plan' ? (
          <PanelPlan
            brawlers={byIdAll}
            fallback={modes.find((m) => m.key === null)?.entries ?? []}
            onPick={(id) => {
              const next = all.find((b) => b.brawlerId === id);
              if (next) choose(next);
            }}
          />
        ) : shown.length === 0 ? (
          <p className="px-1 py-3 text-center text-[11px] text-muted">{t('builds.none')}</p>
        ) : view === 'worth' ? (
          worth === null ? (
            <p className="px-1 py-3 text-center text-[11px] text-muted">{t('build.loading')}</p>
          ) : worthRows.length === 0 ? (
            <p className="px-1 py-3 text-center text-[11px] leading-relaxed text-muted">{t('worth.none')}</p>
          ) : (
            <div className="space-y-1.5">
              <ol className="divide-y divide-white/5 rounded-lg bg-black/15">
                {worthRows.map(({ item, b }) => (
                  <li key={`${item.brawlerId}:${item.kind}`}>
                    <WorthRow
                      item={item}
                      owned={account.owned?.get(item.brawlerId) ?? (account.owned ? null : undefined)}
                      brawler={{ name: b.localName, imageUrl: b.imageUrl }}
                      onPick={() => choose(b)}
                    />
                  </li>
                ))}
              </ol>
              <p className="px-1 text-[10px] leading-relaxed text-muted">{t('worth.caveat')}</p>
            </div>
          )
        ) : view === 'tier' ? (
          <div className="space-y-1.5">
            {rows.map((r) => (
              <div key={r.tier ?? '-'} className="flex gap-1.5 rounded-lg bg-black/15 p-1">
                <span
                  className="display grid w-8 shrink-0 place-items-center rounded-md border-2 border-ink text-lg leading-none text-white shadow-[0_2px_0_rgba(0,0,0,0.35)]"
                  style={{ background: r.tier ? TIER_COLOR[r.tier] : '#3a4466' }}
                  title={r.tier ? undefined : t('builds.noTier')}
                >
                  {r.tier ?? '?'}
                </span>
                <ul className="grid min-w-0 flex-1 gap-1" style={{ gridTemplateColumns: `repeat(auto-fill,${size})` }}>
                  {r.list.map((b) => tile(b, false))}
                </ul>
              </div>
            ))}
            {rows.some((r) => r.tier === null) ? <p className="px-1 text-[10px] text-muted">? · {t('builds.noTier')}</p> : null}
          </div>
        ) : (
          <ul className="grid gap-1" style={{ gridTemplateColumns: `repeat(auto-fill,${size})` }}>
            {shown.map((b) => tile(b, true))}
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
