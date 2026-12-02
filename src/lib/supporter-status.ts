/**
 * The status line a Bubble Supporter can put on their profile (2026-12-02,
 * owner): picked in the app from this fixed list, so there is nothing to
 * moderate. Stored as the key in bubble_supporters.status; the profile shows
 * the sentence in the page's language. "main" names the account's trophy
 * main, worked out on the page from the live roster.
 *
 * The app keeps the same keys (Supporter.STATUSES): a key added here needs
 * a string there in every language, and an app that does not know a key
 * shows none.
 */
export const SUPPORTER_STATUSES = {
  duo: 'Looking for a duo',
  club: 'Looking for a club',
  trophies: 'Pushing trophies',
  ranked: 'Grinding Ranked',
  masters: 'Pushing for Masters',
  fun: 'Playing for fun',
  main: 'Main: {brawler}',
} as const;

export type SupporterStatus = keyof typeof SUPPORTER_STATUSES;

export function isSupporterStatus(value: unknown): value is SupporterStatus {
  return typeof value === 'string' && Object.hasOwn(SUPPORTER_STATUSES, value);
}
