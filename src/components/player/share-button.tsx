'use client';

import { Check, Share2 } from 'lucide-react';
import { useState } from 'react';
import { useT } from '@/components/i18n/use-t';
import { haptic } from '@/lib/haptics';

/**
 * Shares the current profile, or copies its link.
 *
 * The page already renders a full share card through `opengraph-image`, so the
 * link is the whole payload — nothing has to be generated here. Uses the Web
 * Share API where it exists (which is where sharing is actually done, on a
 * phone) and falls back to the clipboard everywhere else.
 */
export function ShareButton({
  title,
  text,
  compact = false,
  url,
}: {
  title: string;
  text: string;
  /** The link to share instead of this page's (a Bubble Supporter's short link). */
  url?: string;
  /** Icon only, for the profile header on a phone. */
  compact?: boolean;
}) {
  const t = useT();
  const [copied, setCopied] = useState(false);

  async function share() {
    const link = url ?? window.location.href;

    if (navigator.share) {
      try {
        await navigator.share({ title, text, url: link });
        haptic('success');
        return;
      } catch {
        // Cancelling the sheet rejects, which is not a failure worth reporting
        // — fall through to the clipboard so the click still did something.
      }
    }

    try {
      await navigator.clipboard.writeText(link);
      haptic('success');
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard permission can be refused outright; the button simply does
      // nothing rather than throwing up an error for a non-essential action.
    }
  }

  return (
    <button
      type="button"
      onClick={share}
      /* Deliberately the same shape as FavoriteButton: the two sit side by
         side in the profile header, and a different radius, padding and weight
         on each made them read as two unrelated controls that happened to be
         adjacent. */
      aria-label={compact ? (copied ? t('Link copied') : t('Share this profile')) : undefined}
      className={`inline-flex items-center justify-center gap-2 rounded-xl border border-border bg-surface-2 text-sm font-semibold text-muted transition-colors hover:border-brand/40 hover:text-foreground ${
        compact ? 'size-9 shrink-0' : 'w-full px-3.5 py-2'
      }`}
    >
      {copied ? <Check className="size-4 text-victory" /> : <Share2 className="size-4" />}
      {compact ? null : copied ? t('Link copied') : t('Share')}
    </button>
  );
}
