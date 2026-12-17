/**
 * "Worth buying?" (2026-12-17): for each brawler's hypercharge and Buffies,
 * how players who have one do against players who don't, on that brawler.
 *
 * Only players at power 11 (where all of them can be bought), and compared
 * within trophy bands on the brawler, weighted the way the owners are spread,
 * so a hypercharge is not credited with its owners simply being further
 * along. What is left still says who wins more, not why: the panel words it
 * that way, and an owner who plays better for other reasons is not taken out.
 *
 * Rows come from one pass over the roll-ups (stats computeAllUpgradeWorth),
 * one per brawler, trophy band and combination of the four flags.
 */

export type WorthKind = 'hyperCharge' | 'buffieGadget' | 'buffieStarPower' | 'buffieHyperCharge';

export interface WorthRow {
  brawlerId: number;
  /** Trophy band on the brawler (0-4, 250 trophies each, the last open-ended). */
  band: number;
  hc: boolean;
  bg: boolean;
  bs: boolean;
  bh: boolean;
  players: number;
  wins: number;
  decided: number;
}

export interface Worth {
  /** Win rate of owners, banded and weighted as the owners are spread. */
  withRate: number;
  /** Win rate of players without it, weighted the same way. */
  withoutRate: number;
  delta: number;
  players: { with: number; without: number };
}

/** A band is compared only with this many decided games on each side. */
export const BAND_MIN_DECIDED = 200;
/** And a brawler's item only with this many players and decided games on each side in all. */
export const MIN_PLAYERS = 150;
export const MIN_DECIDED = 1500;

const KINDS: { kind: WorthKind; has: (r: WorthRow) => boolean; among: (r: WorthRow) => boolean }[] = [
  { kind: 'hyperCharge', has: (r) => r.hc, among: () => true },
  { kind: 'buffieGadget', has: (r) => r.bg, among: () => true },
  { kind: 'buffieStarPower', has: (r) => r.bs, among: () => true },
  // A hypercharge Buffie needs the hypercharge: compared among its owners only.
  { kind: 'buffieHyperCharge', has: (r) => r.bh, among: (r) => r.hc },
];

function compare(rows: WorthRow[], has: (r: WorthRow) => boolean): Worth | null {
  const bands = new Map<number, { w: [number, number, number]; o: [number, number, number] }>();
  for (const r of rows) {
    const cell = bands.get(r.band) ?? { w: [0, 0, 0], o: [0, 0, 0] };
    const side = has(r) ? cell.w : cell.o;
    side[0] += r.players;
    side[1] += r.wins;
    side[2] += r.decided;
    bands.set(r.band, cell);
  }
  let weight = 0;
  let withSum = 0;
  let withoutSum = 0;
  const players = { with: 0, without: 0 };
  const decided = { with: 0, without: 0 };
  for (const { w, o } of bands.values()) {
    if (w[2] < BAND_MIN_DECIDED || o[2] < BAND_MIN_DECIDED) continue;
    weight += w[2];
    withSum += w[2] * (w[1] / w[2]);
    withoutSum += w[2] * (o[1] / o[2]);
    players.with += w[0];
    players.without += o[0];
    decided.with += w[2];
    decided.without += o[2];
  }
  if (players.with < MIN_PLAYERS || players.without < MIN_PLAYERS) return null;
  if (decided.with < MIN_DECIDED || decided.without < MIN_DECIDED) return null;
  const withRate = Math.round((withSum / weight) * 1000) / 1000;
  const withoutRate = Math.round((withoutSum / weight) * 1000) / 1000;
  return { withRate, withoutRate, delta: Math.round((withRate - withoutRate) * 1000) / 1000, players };
}

/** Every brawler's comparable items. A brawler or item without enough players on both sides is left out. */
export function upgradeWorth(rows: WorthRow[]): Record<number, Partial<Record<WorthKind, Worth>>> {
  const byBrawler = new Map<number, WorthRow[]>();
  for (const r of rows) byBrawler.set(r.brawlerId, [...(byBrawler.get(r.brawlerId) ?? []), r]);
  const out: Record<number, Partial<Record<WorthKind, Worth>>> = {};
  for (const [brawlerId, list] of byBrawler) {
    for (const { kind, has, among } of KINDS) {
      const worth = compare(list.filter(among), has);
      if (worth) (out[brawlerId] ??= {})[kind] = worth;
    }
  }
  return out;
}
