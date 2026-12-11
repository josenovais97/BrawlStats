'use client';

import { Download, X } from 'lucide-react';
import Image from 'next/image';
import { useEffect, useState } from 'react';

import { BrandMark } from '@/components/brand-mark';
import { useT } from '@/components/i18n/use-t';
import { PLAY_LIVE, PLAY_TEST } from '@/lib/bubble-app';

/**
 * The event Chromium fires when a site meets the installability criteria.
 * Not in the standard DOM lib types, so it is declared here.
 */
interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
}

const DISMISSED_KEY = 'brawlzone:install-dismissed';

/** When the app's bar was last closed (ms since 1970); it stays away for a month. */
const APP_DISMISSED_KEY = 'bz-app-bar';
const MONTH = 30 * 86_400_000;

const PLAY_URL = `${PLAY_TEST.listingUrl}&referrer=${encodeURIComponent('utm_source=brawlzone.net&utm_medium=install_bar')}`;

function closedAppBar(): boolean {
  try {
    return Date.now() - Number(localStorage.getItem(APP_DISMISSED_KEY) || 0) < MONTH;
  } catch {
    return false;
  }
}

/**
 * Offers to install BrawlZone as an app on mobile.
 *
 * 2026-12-11: on Android that is the Google Play app, not a home-screen copy
 * of the site. The copy was taken by 41 people in two weeks, nearly as many as
 * tapped through to Google Play (47), and it has no bubble and no widgets. The
 * browser's own signal still picks the moment (a tap and half a minute in).
 *
 * Only shows when the browser says the site is actually installable, which
 * rules out desktop, already-installed sessions and browsers that do not
 * support it. A dismissal is remembered so it is never nagging.
 */
export function InstallPrompt() {
  const t = useT();
  const [deferred, setDeferred] = useState<BeforeInstallPromptEvent | null>(null);
  const [visible, setVisible] = useState(false);
  const [app, setApp] = useState(false);

  useEffect(() => {
    const android = PLAY_LIVE && /Android/i.test(navigator.userAgent);
    if (android ? closedAppBar() : window.localStorage.getItem(DISMISSED_KEY) === '1') return;

    // Already running as an installed app.
    if (window.matchMedia('(display-mode: standalone)').matches) return;

    function onBeforeInstallPrompt(event: Event) {
      // Keep the event so the prompt can be shown from our own button.
      event.preventDefault();
      setDeferred(event as BeforeInstallPromptEvent);
      setApp(android);
      setVisible(true);
    }

    window.addEventListener('beforeinstallprompt', onBeforeInstallPrompt);
    return () => window.removeEventListener('beforeinstallprompt', onBeforeInstallPrompt);
  }, []);

  /** Closed, or on the way to Google Play: not asked again for a while. */
  function remember() {
    try {
      if (app) window.localStorage.setItem(APP_DISMISSED_KEY, String(Date.now()));
      else window.localStorage.setItem(DISMISSED_KEY, '1');
    } catch {
      // Storage disabled — the banner just reappears next visit.
    }
  }

  function dismiss() {
    setVisible(false);
    remember();
  }

  async function install() {
    if (!deferred) return;
    await deferred.prompt();
    await deferred.userChoice;
    setVisible(false);
    setDeferred(null);
  }

  if (!visible || !deferred) return null;

  if (app) {
    return (
      <div className="fixed inset-x-3 bottom-3 z-50 md:hidden">
        <div className="card card-glow flex items-center gap-3 p-3 shadow-2xl shadow-black/60">
          <Image src="/bubble/app-icon.png" alt="" width={40} height={40} className="size-10 shrink-0 rounded-xl" />
          <div className="min-w-0 flex-1">
            <p className="text-sm font-bold">BrawlZone Bubble</p>
            <p className="text-xs leading-snug text-muted">{t('Reward alerts and the best picks, free')}</p>
          </div>
          <a
            href={PLAY_URL}
            rel="noopener"
            onClick={remember}
            aria-label={t('Get it on Google Play')}
            data-umami-event="play_store"
            data-umami-event-from="install-bar"
            className="btn-game inline-flex shrink-0 items-center gap-1.5 bg-brand px-3 py-2 text-sm text-[#1a1200] hover:bg-brand-strong"
          >
            <Download aria-hidden className="size-4" />{t('Install')}</a>
          <button
            type="button"
            onClick={dismiss}
            aria-label={t('Dismiss install prompt')}
            className="grid size-8 shrink-0 place-items-center rounded-lg text-muted hover:bg-surface-2"
          >
            <X className="size-4" />
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="fixed inset-x-3 bottom-3 z-50 md:hidden">
      <div className="card card-glow flex items-center gap-3 p-3 shadow-2xl shadow-black/60">
        <BrandMark className="size-10 shrink-0" />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-bold">{t('Install BrawlZone')}</p>
          <p className="truncate text-xs text-muted">{t('Add it to your home screen')}</p>
        </div>
        <button
          type="button"
          onClick={install}
          className="btn-game inline-flex shrink-0 items-center gap-1.5 bg-brand hover:bg-brand-strong px-3 py-2 text-sm text-[#1a1200]"
        >
          <Download className="size-4" />{t('Install')}</button>
        <button
          type="button"
          onClick={dismiss}
          aria-label={t('Dismiss install prompt')}
          className="grid size-8 shrink-0 place-items-center rounded-lg text-muted hover:bg-surface-2"
        >
          <X className="size-4" />
        </button>
      </div>
    </div>
  );
}
