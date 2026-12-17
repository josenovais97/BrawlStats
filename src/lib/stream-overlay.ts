/**
 * The stream overlay (Bubble, 2026-12-17): a browser source for OBS that
 * shows a player's Ranked rank, elo and record for the stream so far.
 *
 * The page keeps its own tally in the browser source's storage: the elo it
 * first saw and when, and every Ranked game it has seen since (the battle log
 * holds only the last 25, so a long stream is counted as it goes). A tally
 * older than twelve hours is a new stream.
 */

export interface OverlayGame {
  /** The battle log's time, "20261217T132455.000Z". */
  t: string;
  win: boolean;
}

export interface OverlayData {
  name: string;
  elo: number | null;
  rank: string | null;
  rankIcon: string | null;
  next: string | null;
  nextIcon: string | null;
  /** Through the current rank, 0-1. */
  share: number | null;
  supporter: boolean;
  games: OverlayGame[];
}

export interface Tally {
  tag: string;
  startAt: number;
  startElo: number | null;
  /** Game time -> won, every Ranked game seen since the start. */
  seen: Record<string, boolean>;
}

export const STREAM_HOURS = 12;
const MAX_SEEN = 400;

/** "20261217T132455.000Z" in milliseconds, or null. */
export function battleTimeMs(t: string): number | null {
  const m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})/.exec(t);
  if (!m) return null;
  return Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6]);
}

/** The tally after one reading: a new one for a new tag or an old stream. */
export function updateTally(prev: Tally | null, tag: string, data: OverlayData, now: number): Tally {
  const fresh = !prev || prev.tag !== tag || now - prev.startAt > STREAM_HOURS * 3600_000;
  const tally: Tally = fresh ? { tag, startAt: now, startElo: data.elo, seen: {} } : { ...prev, seen: { ...prev.seen } };
  if (tally.startElo === null && data.elo !== null) tally.startElo = data.elo;
  for (const g of data.games) {
    const at = battleTimeMs(g.t);
    // Only games that ended after the overlay came up count for this stream.
    if (at === null || at < tally.startAt) continue;
    tally.seen[g.t] = g.win;
  }
  const keys = Object.keys(tally.seen);
  if (keys.length > MAX_SEEN) {
    for (const k of keys.sort().slice(0, keys.length - MAX_SEEN)) delete tally.seen[k];
  }
  return tally;
}

export function record(tally: Tally): { wins: number; losses: number } {
  const results = Object.values(tally.seen);
  const wins = results.filter(Boolean).length;
  return { wins, losses: results.length - wins };
}

/** Elo won or lost since the start, or null when either end is unknown. */
export function eloChange(tally: Tally, elo: number | null): number | null {
  return tally.startElo === null || elo === null ? null : elo - tally.startElo;
}

/** Themes: two for everyone, the rest for Bubble Supporters (the app's colours). */
export const OVERLAY_THEMES = ['navy', 'clear', 'obsidian', 'ruby', 'galaxy', 'holo', 'gold'] as const;
export type OverlayTheme = (typeof OVERLAY_THEMES)[number];
export const FREE_THEMES: ReadonlySet<OverlayTheme> = new Set(['navy', 'clear']);

export function overlayTheme(asked: string | null, supporter: boolean): OverlayTheme {
  const t = (OVERLAY_THEMES as readonly string[]).includes(asked ?? '') ? (asked as OverlayTheme) : 'navy';
  return FREE_THEMES.has(t) || supporter ? t : 'navy';
}
