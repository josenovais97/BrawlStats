'use client';

/**
 * The upgrade planner (2026-12-17): the Builds tab's "My plan" view. Where
 * the next coins go for Ranked at the player's rank, with what each step
 * costs (lib/upgrade-plan says how it is chosen). The first three for
 * everyone; the whole plan and its total for Bubble Supporters.
 */
import Image from 'next/image';
import { useEffect, useMemo, useState } from 'react';

import { bracketLabel, loadBracket, panelBracket } from '@/components/bubble/bracket-data';
import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { PanelEntry } from '@/components/bubble/panel-tiers';
import { useWorth } from '@/components/bubble/panel-worth';
import { useBubbleAccount } from '@/components/bubble/use-bubble-account';
import { RANK_BRACKETS } from '@/lib/rank-brackets';
import { panelTrack } from '@/lib/panel-telemetry';
import { TIER_COLOR } from '@/lib/tiers';
import { buildPlan, type PlanStep } from '@/lib/upgrade-plan';

const FREE_ITEMS = 3;

interface SupporterBridge {
  isSupporter?: () => boolean;
  openSupporter?: (from: string) => void;
}

/** Whether the app says this phone has Bubble Supporter; null outside the app or in an app that cannot say. */
function useSupporter(): { active: boolean | null; canOpen: boolean } {
  const [state, setState] = useState<{ active: boolean | null; canOpen: boolean }>({ active: null, canOpen: false });
  useEffect(() => {
    const app = (window as Window & { BrawlZoneApp?: SupporterBridge }).BrawlZoneApp;
    let active: boolean | null = null;
    try {
      if (typeof app?.isSupporter === 'function') active = Boolean(app.isSupporter());
    } catch {
      active = null;
    }
    // Only the app can say, and only after mount.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setState({ active, canOpen: typeof app?.openSupporter === 'function' });
  }, []);
  return state;
}

export function PanelPlan({
  brawlers,
  fallback,
  onPick,
}: {
  brawlers: Map<number, { localName: string; imageUrl: string }>;
  /** Every rank's list, for a player whose rank is not known. */
  fallback: PanelEntry[];
  onPick: (brawlerId: number) => void;
}) {
  const { t, name, lang } = usePanelI18n();
  const account = useBubbleAccount();
  const worth = useWorth();
  const supporter = useSupporter();

  // The player's rank's list, as the Meta tab would show it.
  const [slug, setSlug] = useState<string | null>(null);
  const [entries, setEntries] = useState<PanelEntry[] | null>(null);
  useEffect(() => {
    const chosen = panelBracket(account.rankName);
    // Read from storage (the rank chosen on the Meta tab), so after mount.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setSlug(chosen);
    if (!chosen) {
      setEntries(fallback);
      return;
    }
    let live = true;
    loadBracket(chosen)
      .then((d) => live && setEntries(d.lists.all?.entries?.length ? d.lists.all.entries : fallback))
      .catch(() => live && setEntries(fallback));
    return () => {
      live = false;
    };
  }, [account.rankName, fallback]);

  const plan = useMemo(
    () => (entries && account.owned ? buildPlan(entries, account.owned, worth ?? []) : null),
    [entries, account.owned, worth],
  );

  const bracket = RANK_BRACKETS.find((b) => b.slug === slug) ?? null;
  const n = (x: number) => x.toLocaleString(lang);

  if (!account.tag) return <p className="px-1 py-3 text-center text-[11px] leading-relaxed text-muted">{t('plan.noTag')}</p>;
  if (!plan) return <p className="px-1 py-3 text-center text-[11px] text-muted">{t('build.loading')}</p>;
  if (plan.items.length === 0) return <p className="px-1 py-3 text-center text-[11px] leading-relaxed text-muted">{t('plan.done')}</p>;

  const full = supporter.active === true;
  const shown = full ? plan.items : plan.items.slice(0, FREE_ITEMS);
  const hidden = plan.items.length - shown.length;

  const step = (s: PlanStep) => {
    const label =
      s.kind === 'power'
        ? t('plan.power', { from: s.value ?? 0 })
        : s.kind === 'gears'
          ? t('plan.gears', { n: s.value ?? 1 })
          : s.kind === 'hyperCharge'
            ? `${t('plan.hyperCharge')} +${((s.value ?? 0) * 100).toFixed(1)}`
            : t(s.kind === 'gadget' ? 'plan.gadget' : 'plan.starPower');
    return (
      <span key={s.kind} className="whitespace-nowrap rounded bg-white/8 px-1.5 py-0.5 text-[10px] leading-tight">
        {label}
      </span>
    );
  };

  return (
    <div className="space-y-1.5">
      <p className="px-1 text-[11px] font-bold text-accent-2">
        {bracket ? t('plan.title', { rank: bracketLabel(bracket, name) }) : t('plan.titleAll')}
      </p>
      <ol className="divide-y divide-white/5 rounded-lg bg-black/15">
        {shown.map((item, i) => {
          const b = brawlers.get(item.brawlerId);
          return (
            <li key={item.brawlerId}>
              <button type="button" onClick={() => onPick(item.brawlerId)} className="flex w-full items-center gap-2 px-1.5 py-1.5 text-start">
                <span className="w-3 shrink-0 text-center text-[11px] font-bold text-muted">{i + 1}</span>
                <span className="relative shrink-0">
                  <Image src={b?.imageUrl ?? ''} alt="" width={34} height={34} className="size-[34px] rounded-md bg-surface-2" unoptimized />
                  <span
                    aria-hidden
                    className="display absolute -right-1 -top-1 grid size-4 place-items-center rounded-[5px] border border-ink text-[9px] leading-none text-white"
                    style={{ background: TIER_COLOR[item.tier] }}
                  >
                    {item.tier}
                  </span>
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-[12px] font-bold leading-tight">{b?.localName ?? ''}</span>
                  <span className="mt-0.5 flex flex-wrap gap-1">{item.steps.map(step)}</span>
                </span>
                <span className="shrink-0 text-end text-[10px] leading-tight text-muted">
                  <span className="block font-bold text-white">{t('plan.coins', { n: n(item.coins) })}</span>
                  {item.powerPoints > 0 ? <span className="block">{t('plan.pp', { n: n(item.powerPoints) })}</span> : null}
                </span>
              </button>
            </li>
          );
        })}
      </ol>
      {full ? (
        <p className="px-1 text-[11px] font-bold">{t('plan.total', { coins: n(plan.coins), pp: n(plan.powerPoints) })}</p>
      ) : hidden > 0 && supporter.active === false ? (
        <div className="flex items-center gap-2 rounded-lg bg-brand/10 px-2 py-1.5 text-[11px]">
          <span className="min-w-0 flex-1 leading-snug">{t('plan.more', { n: hidden })}</span>
          {supporter.canOpen ? (
            <button
              type="button"
              onClick={() => {
                panelTrack('panel_plan_unlock', { hidden });
                (window as Window & { BrawlZoneApp?: SupporterBridge }).BrawlZoneApp?.openSupporter?.('plan');
              }}
              className="bz-chip-on shrink-0 px-2 py-0.5"
            >
              {t('reader.unlock')}
            </button>
          ) : null}
        </div>
      ) : null}
      <p className="px-1 text-[10px] leading-relaxed text-muted">{t('plan.how')}</p>
    </div>
  );
}
