/**
 * Ad networks on the website, after AdSense's third refusal (2026-12-03, the
 * owner's OK): Infolinks and Adsterra side by side. Neither asks for
 * exclusivity. AdSense's own loader stays as it was.
 *
 * Plain formats, plus one Adsterra Popunder on a week's test (owner,
 * 2026-12-04, after the first day's banners earned $0.01): at most one per
 * visitor a day, under the same consent and app-page rules as the rest. Still
 * never Social Bar or Smartlink, nor Infolinks InScreen (off in its dashboard).
 */

/** From the Infolinks dashboard ("Integration"). Not a secret: it is in every page. */
export const INFOLINKS = { pid: 3450224, wsid: 0 } as const;

export const INFOLINKS_SRC = 'https://resources.infolinks.com/js/infolinks_main.js';

/**
 * Adsterra units, from its dashboard ("Get code"). A unit left empty is not
 * shown and reserves no space.
 */
export const ADSTERRA = {
  /** 320x50 at the top of every page. `src` is the script address in their code. */
  top: { key: 'e94162dc478ac8bdc89719a4c4b6cb43', src: 'https://bauval.org/22/e94162dc478ac8bdc89719a4c4b6cb43', width: 320, height: 50 },
  /** 300x250 at the end of every page, and mid-page on /rewards and brawler pages. */
  rectangle: { key: 'bb00a70428be788e817bd64887665ac8', src: 'https://bauval.org/22/bb00a70428be788e817bd64887665ac8', width: 300, height: 250 },
  /** 728x90 at the top in place of the 320x50, where the screen is wide enough (`WIDE_TOP_QUERY`). */
  leaderboard: { key: '061672bcf1d5ccc8cd0fe139e32abf98', src: 'https://bauval.org/22/061672bcf1d5ccc8cd0fe139e32abf98', width: 728, height: 90 },
  /** 160x600 fixed beside the content on the right, on wide screens only (`RAIL_QUERY`). */
  rail: { key: '99e99fccf9b0eda90bb3ef2630b695b7', src: 'https://bauval.org/22/99e99fccf9b0eda90bb3ef2630b695b7', width: 160, height: 600 },
  /** Native banner above the footer: its script address and the id of the div it fills. */
  native: { src: 'https://bauval.org/21/3b16a61156d00f444e378bb3a99375c6', container: 'container-3b16a61156d00f444e378bb3a99375c6' },
  /** Popunder (placement 32656244): their script opens a tab behind the page on the visitor's next tap. */
  popunder: { src: 'https://abscloud.org/1/ac564050f826d7cbe3c8508b8ff9de4e' },
};

export type BannerUnit = 'top' | 'rectangle' | 'leaderboard' | 'rail';

/**
 * Where the 728x90 replaces the 320x50: 728px plus main's 24px padding on each
 * side, with room to spare. The layout reserves the same sizes with
 * `min-[800px]:`, so keep the two in step.
 */
export const WIDE_TOP_PX = 800;
export const WIDE_TOP_QUERY = `(min-width: ${WIDE_TOP_PX}px)`;

/**
 * Where the 160x600 rail fits: beside main's 72rem (1152px) column with a gap,
 * and tall enough to sit under the sticky header without running off screen.
 */
export const RAIL_MIN_WIDTH_PX = 1536;
export const RAIL_QUERY = `(min-width: ${RAIL_MIN_WIDTH_PX}px) and (min-height: 720px)`;

/** True when a banner unit has what it needs to run. */
export function bannerReady(unit: { key: string; src: string }): boolean {
  return /^[0-9a-f]{16,}$/i.test(unit.key) && /^https:\/\//.test(unit.src);
}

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
 * that is the Bubble panel (Builds tab) and the app's own profile and daily
 * puzzle. The app's Play listing and Data safety form cover AdMob only, and
 * Play's ad rules apply to anything shown inside the app. No ad message there
 * either.
 */
const APP_PAGES = [
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/bubble\/panel(?:\/|$)/,
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/player\/[^/]+\/app(?:\/|$)/,
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/daily-challenge\/app(?:\/|$)/,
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

/** The page Adsterra's banner code expects, alone in its own frame. */
export function bannerDoc(unit: { key: string; src: string; width: number; height: number }): string {
  const options = JSON.stringify({ key: unit.key, format: 'iframe', height: unit.height, width: unit.width, params: {} });
  return `<!doctype html><html><head><meta charset="utf-8"><style>html,body{margin:0;padding:0;overflow:hidden;background:transparent}</style></head><body><script>atOptions=${options};</script><script data-cfasync="false" src="${unit.src}" onerror="window.__bzBlocked=true"></script></body></html>`;
}
