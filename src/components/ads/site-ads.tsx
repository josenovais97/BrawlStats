'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useEffect, useRef, useSyncExternalStore } from 'react';

import { useLocale } from '@/components/i18n/use-locale';
import { localePath, type Locale } from '@/lib/i18n';
import {
  AD_CHOICE_KEY,
  ADSTERRA,
  INFOLINKS,
  INFOLINKS_SRC,
  adsAllowed,
  bannerDoc,
  bannerReady,
  isAdFree,
  isAppPage,
  nativeReady,
  needsConsent,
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
  document.body.append(s);
}

/** Saves the answer. Saying no after ads have loaded reloads the page, which is the only way to unload them. */
export function chooseAds(choice: AdChoice) {
  try {
    localStorage.setItem(AD_CHOICE_KEY, choice);
  } catch {}
  if (choice === 'no' && infolinksLoaded) {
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
 * shows a one-time notice elsewhere, and loads Infolinks where allowed. Never
 * on the pages the Android app shows inside itself.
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
    if (on) loadInfolinks();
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

/**
 * One Adsterra banner, alone in a sandboxed frame: their code reads a global
 * (`atOptions`), so two on a page would collide, and the sandbox has no
 * `allow-top-navigation`, so neither their script nor the ad inside it (the
 * flags carry down) can send the page elsewhere; clicks open a new tab.
 * `allow-same-origin` is there because ad code that touches cookies or
 * storage throws in an opaque origin and then shows nothing. The space is
 * held from the first paint so the page does not jump when the ad arrives;
 * it is given back only when the visitor says no.
 */
export function AdsterraBanner({ unit, className }: { unit: BannerUnit; className?: string }) {
  const path = usePathname() ?? '/';
  const s = useAdState();
  const on = useAdsOn();
  const cfg = ADSTERRA[unit];
  if (!PROD || !bannerReady(cfg) || isAdFree(path) || s.choice === 'no') return null;
  return (
    <div className={className}>
      <div className="mx-auto" style={{ width: cfg.width, height: cfg.height }}>
        {on ? (
          <iframe
            key={path}
            title="Ad"
            srcDoc={bannerDoc(cfg)}
            width={cfg.width}
            height={cfg.height}
            scrolling="no"
            sandbox="allow-scripts allow-same-origin allow-popups allow-popups-to-escape-sandbox"
            className="block border-0"
          />
        ) : null}
      </div>
    </div>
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
    el.append(box, s);
    return () => el.replaceChildren();
  }, [on, path]);

  if (!on) return null;
  return <div ref={host} className={className} />;
}
