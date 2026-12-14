'use client';

import { BarChart3, ChevronDown, ChevronUp, Hammer, LayoutGrid, Shield, Trophy, Users, type LucideIcon } from 'lucide-react';

import { usePanelI18n } from '@/components/bubble/panel-i18n';
import { ALL_TABS, editorOrder, moveTab, toggleTab, type Tab } from '@/components/bubble/panel-tabs';

const ICON: Record<Tab, LucideIcon> = {
  meta: BarChart3,
  comps: Users,
  draft: LayoutGrid,
  counters: Shield,
  builds: Hammer,
  trophies: Trophy,
};

/**
 * The panel's own settings (2026-12-14): tick the tabs you use, put them in
 * order. Changes apply at once; Done closes. See panel-tabs for the rules.
 */
export function PanelCustomize({
  shown,
  onChange,
  onClose,
}: {
  shown: Tab[];
  onChange: (next: Tab[]) => void;
  onClose: () => void;
}) {
  const { t } = usePanelI18n();
  return (
    <div className="bz-panel mx-1 px-3 py-3">
      <p className="display text-base uppercase">{t('custom.title')}</p>
      <p className="mt-0.5 text-[11px] text-muted">{t('custom.sub')}</p>
      <ul className="mt-2.5 space-y-1.5">
        {editorOrder(shown).map((key) => {
          const on = shown.includes(key);
          const at = shown.indexOf(key);
          const Icon = ICON[key];
          return (
            <li key={key} className="flex items-center gap-1.5">
              <button
                type="button"
                role="checkbox"
                aria-checked={on}
                onClick={() => onChange(toggleTab(shown, key))}
                className={`flex min-w-0 flex-1 items-center gap-2 px-3 py-2 text-start ${on ? 'bz-chip-on' : 'bz-chip opacity-60'}`}
              >
                <Icon className="size-4 shrink-0" strokeWidth={2.6} aria-hidden />
                <span className="flex min-w-0 flex-col">
                  <span className="truncate text-[14px] leading-tight">{t(`tab.${key}` as const)}</span>
                  <span className="mt-0.5 truncate font-sans text-[11px] font-normal leading-snug text-muted [text-shadow:none]">
                    {t(`chooser.${key}` as const)}
                  </span>
                </span>
              </button>
              {on && shown.length > 1 ? (
                <span className="flex shrink-0 flex-col gap-0.5">
                  <button
                    type="button"
                    disabled={at === 0}
                    onClick={() => onChange(moveTab(shown, key, -1))}
                    aria-label={`${t('custom.up')}: ${t(`tab.${key}` as const)}`}
                    className="bz-chip grid h-5 w-8 place-items-center p-0 disabled:opacity-30"
                  >
                    <ChevronUp className="size-3.5" aria-hidden />
                  </button>
                  <button
                    type="button"
                    disabled={at === shown.length - 1}
                    onClick={() => onChange(moveTab(shown, key, 1))}
                    aria-label={`${t('custom.down')}: ${t(`tab.${key}` as const)}`}
                    className="bz-chip grid h-5 w-8 place-items-center p-0 disabled:opacity-30"
                  >
                    <ChevronDown className="size-3.5" aria-hidden />
                  </button>
                </span>
              ) : null}
            </li>
          );
        })}
      </ul>
      <div className="mt-3 flex gap-2">
        {shown.length < ALL_TABS.length ? (
          <button type="button" onClick={() => onChange([...ALL_TABS])} className="bz-chip flex-1 px-3 py-2 text-[13px]">
            {t('custom.all')}
          </button>
        ) : null}
        <button type="button" onClick={onClose} className="bz-chip-on flex-1 px-3 py-2 text-[13px]">
          {t('custom.done')}
        </button>
      </div>
    </div>
  );
}
