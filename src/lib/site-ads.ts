/**
 * Ads on the website, after AdSense's third refusal (2026-12-03, the owner's
 * OK). AdSense's own loader stays as it was.
 *
 * One Adsterra native block, which is what pays: over Dec 3-8 the four banners
 * took ~5,500 impressions for $0.01 while it made $0.75 from 458. Tried and
 * dropped on 2026-12-11 (owner's OK):
 * - the Popunder: ~$0.08 a day, and it took the visitor's first tap. Outside
 *   Europe 88% of phone visitors to /rewards claimed one before it and 34%
 *   after; in Europe, asked first, 87% and 81%. Do not bring it back.
 * - Infolinks: refused the site on Dec 8, so its script earned nothing.
 * Still never Social Bar or Smartlink.
 */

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
};

export type NativeUnit = 'native' | 'nativeTop' | 'nativeMid';

export function nativeReady(unit: { src: string; container: string }): boolean {
  return /^https:\/\//.test(unit.src) && /^container-[0-9a-z]+$/i.test(unit.container);
}

/**
 * A browser nobody is looking at: ads shown to one are invalid traffic on the
 * account. On 2026-12-11 three in four "US visitors" were one setup, desktop
 * Linux Chrome, a page each. Chrome on a phone also says X11 Linux when it
 * asks for the desktop site, and its touch screen tells it apart.
 */
export function looksAutomated(ua: string, webdriver: boolean, touchPoints: number): boolean {
  return webdriver || /Headless/i.test(ua) || (/X11; Linux/.test(ua) && touchPoints === 0);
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
  // 2026-12-17: the stream overlay the app links to, on a streamer's video.
  /^(?:\/(?:es|pt|tr|de|ru|fr))?\/bubble\/overlay(?:\/|$)/,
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

/**
 * Our own card in the top slot where no ad can load (2026-12-15, owner's OK):
 * the visitor said no, has not answered yet (Europe), or blocks ads. The
 * Bubble app on Android, the Instagram account on everything else, and on
 * Android too where the page already leads with the app.
 */
export type HouseCard = 'bubble' | 'instagram';

const LEADS_WITH_APP = /^(?:\/(?:es|pt|tr|de|ru|fr))?(?:\/(?:rewards|bubble)?)?$/;

export function houseCard(path: string, ua: string): HouseCard {
  return /Android/i.test(ua) && !LEADS_WITH_APP.test(path) ? 'bubble' : 'instagram';
}

/** A card closed or tapped stays away this long. */
export const HOUSE_REST_MS = 30 * 86_400_000;
