'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useCallback, useEffect, useRef, useSyncExternalStore } from 'react';

import { useLocale } from '@/components/i18n/use-locale';
import { localePath, type Locale } from '@/lib/i18n';
import {
  AD_CHOICE_KEY,
  ADSTERRA,
  INFOLINKS,
  INFOLINKS_SRC,
  POPUNDER_KEY,
  RAIL_QUERY,
  WIDE_TOP_QUERY,
  adsAllowed,
  bannerDoc,
  bannerReady,
  isAdFree,
  isAppPage,
  nativeReady,
  needsConsent,
  popunderDue,
  showMessage,
  traceCountry,
  type AdChoice,
  type BannerUnit,
} from '@/lib/site-ads';

/**
 * Infolinks and Adsterra on the website (see `lib/site-ads`). One small store
 * holds where the visitor is and what they answered, shared by the message,
 * the slots and the footer's "Ad choices".
 *
 * Production only: a dev server would otherwise load real ads and count
 * impressions against the account.
 */
const PROD = process.env.NODE_ENV === 'production';

type State = { ready: boolean; ask: boolean; choice: AdChoice | null };

const SERVER: State = { ready: false, ask: true, choice: null };
let state: State = SERVER;
const listeners = new Set<() => void>();

function set(next: Partial<State>) {
  state = { ...state, ...next };
  for (const l of listeners) l();
}

function subscribe(l: () => void) {
  listeners.add(l);
  return () => {
    listeners.delete(l);
  };
}

function readChoice(): AdChoice | null {
  try {
    const v = localStorage.getItem(AD_CHOICE_KEY);
    return v === 'yes' || v === 'no' || v === 'seen' ? v : null;
  } catch {
    return null;
  }
}

let started = false;

/** Reads the stored answer, then the country from Cloudflare (time zone if that fails). */
function start() {
  if (started) return;
  started = true;
  const choice = readChoice();
  const tz = Intl.DateTimeFormat().resolvedOptions().timeZone ?? '';
  let cached: string | null = null;
  try {
    cached = sessionStorage.getItem('bz-loc');
  } catch {}
  if (cached !== null) {
    set({ ready: true, ask: needsConsent(cached || null, tz), choice });
    return;
  }
  const signal = typeof AbortSignal.timeout === 'function' ? AbortSignal.timeout(3000) : undefined;
  fetch('/cdn-cgi/trace', { cache: 'no-store', signal })
    .then((r) => (r.ok ? r.text() : ''))
    .catch(() => '')
    .then((text) => {
      const country = traceCountry(text);
      try {
        sessionStorage.setItem('bz-loc', country ?? '');
      } catch {}
      set({ ready: true, ask: needsConsent(country, tz), choice });
    });
}

/** How long after a unit's code runs before it is judged filled or empty. */
const FILL_CHECK_MS = 8000;

/**
 * Whether an ad actually showed, reported to Umami (cookieless, no personal
 * data) as `ad_fill` {unit, result}; the event carries the page. The only
 * proof that ads display for real visitors: the networks serve nothing to a
 * server, and a bot loading real ads would be invalid traffic on the
 * accounts. `blocked` = the network's script never loaded (an ad blocker).
 */
function reportFill(unit: string, result: 'filled' | 'empty' | 'blocked') {
  (window as Window & { umami?: { track: (e: string, d?: Record<string, unknown>) => void } }).umami?.track('ad_fill', {
    unit,
    result,
  });
}

let infolinksLoaded = false;

function loadInfolinks() {
  if (infolinksLoaded) return;
  infolinksLoaded = true;
  const w = window as unknown as Record<string, unknown>;
  w.infolinks_pid = INFOLINKS.pid;
  w.infolinks_wsid = INFOLINKS.wsid;
  const s = document.createElement('script');
  s.src = INFOLINKS_SRC;
  s.async = true;
  let blocked = false;
  s.onerror = () => {
    blocked = true;
  };
  document.body.append(s);
  // Infolinks' own elements carry IL_ ids and classes (in-text links, the bottom bar).
  window.setTimeout(() => {
    const shown = document.querySelector('[id^="IL_"], [class*="IL_"], iframe[src*="infolinks"]');
    reportFill('infolinks', blocked ? 'blocked' : shown ? 'filled' : 'empty');
  }, FILL_CHECK_MS + 4000);
}

let popunderArmed = false;

/**
 * Adsterra's popunder: their script waits for the visitor's next tap and
 * opens its tab behind the page then. Loaded once per page load, and only if
 * the visitor has not tapped with it armed in the last 24 hours; that tap is
 * what gets stored. `filled` in `ad_fill` means armed, not that a tab opened.
 */
function armPopunder() {
  if (popunderArmed) return;
  let last: number | null = null;
  try {
    const v = localStorage.getItem(POPUNDER_KEY);
    last = v === null ? null : Number(v);
  } catch {}
  if (!popunderDue(last, Date.now())) return;
  popunderArmed = true;
  const s = document.createElement('script');
  s.async = true;
  s.dataset.cfasync = 'false';
  s.src = ADSTERRA.popunder.src;
  s.onerror = () => reportFill('popunder', 'blocked');
  s.onload = () => {
    reportFill('popunder', 'filled');
    const stamp = () => {
      try {
        localStorage.setItem(POPUNDER_KEY, String(Date.now()));
      } catch {}
    };
    document.addEventListener('click', stamp, { capture: true, once: true });
  };
  document.body.append(s);
}

/** A banner frame, judged once per page: anything visible beside their two scripts is an ad. */
function checkBanner(frame: HTMLIFrameElement, unit: string) {
  window.setTimeout(() => {
    if (!frame.isConnected) return;
    let result: 'filled' | 'empty' | 'blocked' = 'empty';
    try {
      const w = frame.contentWindow as (Window & { __bzBlocked?: boolean }) | null;
      const d = frame.contentDocument;
      if (w?.__bzBlocked) result = 'blocked';
      else if (d?.body && (d.querySelector('iframe, img') || [...d.body.children].some((c) => c.tagName !== 'SCRIPT' && c.getBoundingClientRect().height > 0))) {
        result = 'filled';
      }
    } catch {}
    reportFill(unit, result);
  }, FILL_CHECK_MS);
}

/** Saves the answer. Saying no after ads have loaded reloads the page, which is the only way to unload them. */
export function chooseAds(choice: AdChoice) {
  try {
    localStorage.setItem(AD_CHOICE_KEY, choice);
  } catch {}
  if (choice === 'no' && (infolinksLoaded || popunderArmed)) {
    window.location.reload();
    return;
  }
  set({ choice });
}

/** The footer's "Ad choices": shows the message again. */
export function askAgain() {
  try {
    localStorage.removeItem(AD_CHOICE_KEY);
  } catch {}
  set({ choice: null });
}

function useAdState(): State {
  return useSyncExternalStore(subscribe, () => state, () => SERVER);
}

/** Whether ads may load on this page right now. */
function useAdsOn(): boolean {
  const path = usePathname() ?? '/';
  const s = useAdState();
  return PROD && s.ready && !isAdFree(path) && adsAllowed(s.ask, s.choice);
}

const COPY: Record<Locale, { ask: string; notice: string; yes: string; no: string; ok: string; privacy: string; label: string }> = {
  en: {
    ask: 'BrawlZone is free because of ads. Our ad partners use cookies to pick them.',
    notice: 'BrawlZone is free because of ads. Our ad partners may use cookies.',
    yes: 'Accept', no: 'No thanks', ok: 'OK', privacy: 'Privacy', label: 'Ads',
  },
  es: {
    ask: 'BrawlZone es gratis gracias a los anuncios. Nuestros socios publicitarios usan cookies para elegirlos.',
    notice: 'BrawlZone es gratis gracias a los anuncios. Nuestros socios publicitarios pueden usar cookies.',
    yes: 'Aceptar', no: 'No, gracias', ok: 'OK', privacy: 'Privacidad', label: 'Anuncios',
  },
  pt: {
    ask: 'O BrawlZone é grátis graças aos anúncios. Nossos parceiros de anúncios usam cookies para escolhê-los.',
    notice: 'O BrawlZone é grátis graças aos anúncios. Nossos parceiros de anúncios podem usar cookies.',
    yes: 'Aceitar', no: 'Não, obrigado', ok: 'OK', privacy: 'Privacidade', label: 'Anúncios',
  },
  tr: {
    ask: 'BrawlZone reklamlar sayesinde ücretsiz. Reklam ortaklarımız reklamları seçmek için çerez kullanır.',
    notice: 'BrawlZone reklamlar sayesinde ücretsiz. Reklam ortaklarımız çerez kullanabilir.',
    yes: 'Kabul et', no: 'Hayır, teşekkürler', ok: 'Tamam', privacy: 'Gizlilik', label: 'Reklamlar',
  },
  de: {
    ask: 'BrawlZone ist dank Werbung kostenlos. Unsere Werbepartner nutzen Cookies, um sie auszuwählen.',
    notice: 'BrawlZone ist dank Werbung kostenlos. Unsere Werbepartner können Cookies nutzen.',
    yes: 'Akzeptieren', no: 'Nein, danke', ok: 'OK', privacy: 'Datenschutz', label: 'Werbung',
  },
  ru: {
    ask: 'BrawlZone бесплатен благодаря рекламе. Наши рекламные партнёры используют cookie, чтобы подбирать её.',
    notice: 'BrawlZone бесплатен благодаря рекламе. Наши рекламные партнёры могут использовать cookie.',
    yes: 'Принять', no: 'Нет, спасибо', ok: 'ОК', privacy: 'Конфиденциальность', label: 'Реклама',
  },
  fr: {
    ask: 'BrawlZone est gratuit grâce à la pub. Nos partenaires publicitaires utilisent des cookies pour la choisir.',
    notice: 'BrawlZone est gratuit grâce à la pub. Nos partenaires publicitaires peuvent utiliser des cookies.',
    yes: 'Accepter', no: 'Non merci', ok: 'OK', privacy: 'Confidentialité', label: 'Publicité',
  },
};

/**
 * In the root layout: asks first in Europe (nothing loads before "Accept"),
 * shows a one-time notice elsewhere, and loads Infolinks and the popunder
 * where allowed. Never on the pages the Android app shows inside itself.
 */
export function SiteAds() {
  const path = usePathname() ?? '/';
  const locale = useLocale();
  const s = useAdState();
  const on = useAdsOn();

  useEffect(() => {
    if (PROD) start();
  }, []);

  useEffect(() => {
    if (!on) return;
    loadInfolinks();
    if (/^https:\/\//.test(ADSTERRA.popunder.src)) armPopunder();
  }, [on]);

  if (!PROD || !s.ready || isAppPage(path) || !showMessage(s.ask, s.choice)) return null;
  const c = COPY[locale];
  return (
    <div role="region" aria-label={c.label} className="fixed inset-x-3 bottom-3 z-[60] mx-auto max-w-xl">
      <div className="card flex flex-wrap items-center gap-x-3 gap-y-2 p-3 text-sm shadow-2xl shadow-black/60">
        <p className="min-w-0 flex-1 text-muted">
          {s.ask ? c.ask : c.notice}{' '}
          <Link
            href={localePath(locale, '/privacy')}
            prefetch={false}
            className="font-semibold text-foreground underline underline-offset-2"
          >
            {c.privacy}
          </Link>
        </p>
        <div className="flex shrink-0 items-center gap-2">
          {s.ask ? (
            <button
              type="button"
              onClick={() => chooseAds('no')}
              className="rounded-lg px-3 py-1.5 text-xs font-semibold text-muted hover:text-foreground"
            >
              {c.no}
            </button>
          ) : null}
          <button
            type="button"
            onClick={() => chooseAds(s.ask ? 'yes' : 'seen')}
            className="btn-game bg-brand px-3 py-1.5 text-xs text-brand-ink hover:bg-brand-strong"
          >
            {s.ask ? c.yes : c.ok}
          </button>
        </div>
      </div>
    </div>
  );
}

/** Whether a media query matches; false on the server and during hydration. */
function useMedia(query: string): boolean {
  const sub = useCallback(
    (l: () => void) => {
      const m = window.matchMedia(query);
      m.addEventListener('change', l);
      return () => m.removeEventListener('change', l);
    },
    [query],
  );
  return useSyncExternalStore(sub, () => window.matchMedia(query).matches, () => false);
}

/**
 * One Adsterra banner, alone in a sandboxed frame: their code reads a global
 * (`atOptions`), so two on a page would collide, and the sandbox has no
 * `allow-top-navigation`, so neither their script nor the ad inside it (the
 * flags carry down) can send the page elsewhere; clicks open a new tab.
 * `allow-same-origin` is there because ad code that touches cookies or
 * storage throws in an opaque origin and then shows nothing. A new frame per
 * page, so each page view is its own impression.
 */
function BannerFrame({ unit }: { unit: BannerUnit }) {
  const path = usePathname() ?? '/';
  const cfg = ADSTERRA[unit];
  return (
    <iframe
      key={path}
      title="Ad"
      srcDoc={bannerDoc(cfg)}
      width={cfg.width}
      height={cfg.height}
      scrolling="no"
      sandbox="allow-scripts allow-same-origin allow-popups allow-popups-to-escape-sandbox"
      className="block border-0"
      onLoad={(e) => checkBanner(e.currentTarget, unit)}
    />
  );
}

/** Whether a page slot exists at all: its space stays reserved until the visitor says no. */
function useSlot(): { show: boolean; on: boolean } {
  const path = usePathname() ?? '/';
  const s = useAdState();
  const on = useAdsOn();
  return { show: PROD && !isAdFree(path) && s.choice !== 'no', on };
}

/**
 * A banner in the page. The space is held from the first paint so the page
 * does not jump when the ad arrives.
 */
export function AdsterraBanner({ unit, className }: { unit: 'rectangle'; className?: string }) {
  const { show, on } = useSlot();
  const cfg = ADSTERRA[unit];
  if (!show || !bannerReady(cfg)) return null;
  return (
    <div className={className}>
      <div className="mx-auto" style={{ width: cfg.width, height: cfg.height }}>
        {on ? <BannerFrame unit={unit} /> : null}
      </div>
    </div>
  );
}

/**
 * The banner at the top of every page: 320x50 on phones, 728x90 from 800px
 * up. Only the one that fits is loaded (a hidden frame would still count an
 * impression); CSS reserves the right size before the script knows.
 */
export function AdsterraTop({ className }: { className?: string }) {
  const { show, on } = useSlot();
  const wide = useMedia(WIDE_TOP_QUERY);
  const unit: BannerUnit = wide ? 'leaderboard' : 'top';
  if (!show || !bannerReady(ADSTERRA.top) || !bannerReady(ADSTERRA.leaderboard)) return null;
  return (
    <div className={className}>
      <div className="mx-auto h-[50px] w-[320px] min-[800px]:h-[90px] min-[800px]:w-[728px]">
        {on ? <BannerFrame key={unit} unit={unit} /> : null}
      </div>
    </div>
  );
}

/**
 * The 160x600 beside the content, fixed on the right under the sticky header,
 * only where the screen leaves it room (`RAIL_QUERY`). Placed from the
 * viewport's centre, so it sits in the empty margin next to main's 72rem
 * column; below the header and any dialog.
 */
export function AdsterraRail() {
  const { on } = useSlot();
  const fits = useMedia(RAIL_QUERY);
  if (!on || !fits || !bannerReady(ADSTERRA.rail)) return null;
  return (
    <aside
      aria-label="Ad"
      className="fixed top-24 z-30"
      style={{ right: 'calc((100vw - 72rem) / 2 - 11rem)', width: ADSTERRA.rail.width, height: ADSTERRA.rail.height }}
    >
      <BannerFrame unit="rail" />
    </aside>
  );
}

/** Adsterra's native banner: their script fills a div of a fixed id, put in again on each page. */
export function AdsterraNative({ className }: { className?: string }) {
  const path = usePathname() ?? '/';
  const on = useAdsOn() && nativeReady(ADSTERRA.native);
  const host = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = host.current;
    if (!on || !el) return;
    const box = document.createElement('div');
    box.id = ADSTERRA.native.container;
    const s = document.createElement('script');
    s.async = true;
    s.dataset.cfasync = 'false';
    s.src = ADSTERRA.native.src;
    let blocked = false;
    s.onerror = () => {
      blocked = true;
    };
    el.append(box, s);
    const timer = window.setTimeout(() => {
      if (!box.isConnected) return;
      reportFill('native', blocked ? 'blocked' : box.childElementCount > 0 && box.offsetHeight > 0 ? 'filled' : 'empty');
    }, FILL_CHECK_MS);
    return () => {
      window.clearTimeout(timer);
      el.replaceChildren();
    };
  }, [on, path]);

  if (!on) return null;
  return <div ref={host} className={className} />;
}
