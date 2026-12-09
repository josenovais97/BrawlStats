/**
 * Ad networks on the website, after AdSense's third refusal (2026-12-03, the
 * owner's OK): Infolinks and Adsterra side by side. Neither asks for
 * exclusivity. AdSense's own loader stays as it was.
 *
 * Native banners only since 2026-12-08 (owner's OK): over Dec 3-8 the four
 * Adsterra banners took ~5,500 impressions for $0.01 while the one native
 * block made $0.75 from 458. Plus one Adsterra Popunder on a week's test
 * (owner, 2026-12-04): at most one per visitor a day, under the same consent
 * and app-page rules as the rest. Still never Social Bar or Smartlink, nor
 * Infolinks InScreen (off in its dashboard).
 */

/** From the Infolinks dashboard ("Integration"). Not a secret: it is in every page. */
export const INFOLINKS = { pid: 3450224, wsid: 0 } as const;

export const INFOLINKS_SRC = 'https://resources.infolinks.com/js/infolinks_main.js';

/**
 * Adsterra units, from its dashboard ("Get code"). A native unit is its
 * script address and the id of the div it fills; one left empty is not shown.
 */
export const ADSTERRA = {
  /** Native banner at the end of every page, above the footer. Off: Adsterra
      allows one Native Banner unit per site, and it gets more views at the top. */
  native: { src: '', container: '' },
  /** Native banner at the top of every page (NativeBanner_1, placement 32632826; moved here 2026-12-09). */
  nativeTop: { src: 'https://bauval.org/21/3b16a61156d00f444e378bb3a99375c6', container: 'container-3b16a61156d00f444e378bb3a99375c6' },
  /** Native banner mid-page on /rewards and brawler pages. */
  nativeMid: { src: '', container: '' },
  /** Popunder (placement 32656244): their script opens a tab behind the page on the visitor's next tap. */
  popunder: { src: 'https://abscloud.org/1/ac564050f826d7cbe3c8508b8ff9de4e' },
};

export type NativeUnit = 'native' | 'nativeTop' | 'nativeMid';

export function nativeReady(unit: { src: string; container: string }): boolean {
  return /^https:\/\//.test(unit.src) && /^container-[0-9a-z]+$/i.test(unit.container);
}

/** When the visitor last tapped with the popunder armed, in localStorage (ms since 1970). */
export const POPUNDER_KEY = 'bz-pop-at';

/** At most one popunder per visitor in this long. */
export const POPUNDER_GAP_MS = 24 * 60 * 60 * 1000;

/**
 * Whether to arm the popunder on this page load. A time in the future (a
 * clock put back) counts as never, or it would block the unit for good.
 */
export function popunderDue(lastAt: number | null, now: number, gap = POPUNDER_GAP_MS): boolean {
  if (lastAt === null || !Number.isFinite(lastAt) || lastAt > now) return true;
  return now - lastAt >= gap;
}

/**
 * The only pages without ads (owner, 2026-12-03: "only panel no ads, the
 * rest ads in everything"): the pages the Android app shows inside itself,
 * that is the Bubble panel (Builds tab) and the app's own profile, daily
 * puzzle and giveaway. The app's Play listing and Data safety form cover AdMob only, and
 * Play's ad rules apply to anything shown inside the app. No ad message there
 * either.
 */
const APP_PAGES = [
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/bubble\/panel(?:\/|$)/,
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/player\/[^/]+\/app(?:\/|$)/,
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/daily-challenge\/app(?:\/|$)/,
  // 2026-12-09: the giveaway in the app.
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/giveaway\/app(?:\/|$)/,
];

export function isAppPage(path: string): boolean {
  return APP_PAGES.some((re) => re.test(path));
}

/** Pages that never carry an ad, in any language: the app's pages, nothing else. */
export function isAdFree(path: string): boolean {
  return isAppPage(path);
}

/** Where nothing loads before the visitor agrees: the EEA, the UK and Switzerland. */
export const CONSENT_COUNTRIES = new Set([
  'AT', 'BE', 'BG', 'HR', 'CY', 'CZ', 'DK', 'EE', 'FI', 'FR', 'DE', 'GR', 'HU', 'IE', 'IT', 'LV', 'LT',
  'LU', 'MT', 'NL', 'PL', 'PT', 'RO', 'SK', 'SI', 'ES', 'SE', 'IS', 'LI', 'NO', 'GB', 'CH',
]);

/** The country in Cloudflare's /cdn-cgi/trace answer, or null. */
export function traceCountry(text: string): string | null {
  const m = /^loc=([A-Z]{2})$/m.exec(text);
  return m ? m[1] : null;
}

/**
 * Whether to ask first. With no country (the lookup failed), any European
 * time zone counts as Europe: asking someone who did not need it costs a tap,
 * the other mistake costs much more.
 */
export function needsConsent(country: string | null, timeZone: string): boolean {
  if (country && country !== 'XX' && country !== 'T1') return CONSENT_COUNTRIES.has(country);
  return /^Europe\//.test(timeZone) || /^Atlantic\/(?:Azores|Madeira|Canary|Faroe|Reykjavik)$/.test(timeZone);
}

/** The visitor's answer, kept in localStorage: yes / no where asked, `seen` for the notice elsewhere. */
export type AdChoice = 'yes' | 'no' | 'seen';

export const AD_CHOICE_KEY = 'bz-ad-choice';

/** Fired on window when the answer changes, or when the footer's "Ad choices" asks again. */
export const AD_CHOICE_EVENT = 'bz-ad-choice';

/** Ads may load: asked and agreed, or not asked (outside Europe). */
export function adsAllowed(ask: boolean, choice: AdChoice | null): boolean {
  return ask ? choice === 'yes' : true;
}

/** The message is shown until answered (Europe) or acknowledged (elsewhere). */
export function showMessage(ask: boolean, choice: AdChoice | null): boolean {
  return ask ? choice !== 'yes' && choice !== 'no' : choice === null;
}
