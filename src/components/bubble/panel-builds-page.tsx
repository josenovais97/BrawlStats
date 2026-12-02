'use client';

import { PanelBuilds } from '@/components/bubble/panel-builds';
import type { DraftBrawler } from '@/components/bubble/panel-draft';
import { usePanelTheme } from '@/components/bubble/panel-theme';
import type { PanelMode } from '@/components/bubble/panel-tiers';

/**
 * The app's Builds tab (1.47): the panel's Builds view on its own, in the
 * panel's theme (`#th=` from the app, as the panel gets it). No panel header,
 * account card or update notice: the app screen around it already has those.
 */
export function PanelBuildsPage({ modes, roster }: { modes: PanelMode[]; roster: DraftBrawler[] }) {
  usePanelTheme();
  return (
    <div className="mx-auto max-w-2xl">
      <PanelBuilds modes={modes} roster={roster} standalone />
    </div>
  );
}
