/**
 * Brawler levels on the website profile (2026-12-16, owner: "this is all fun,
 * do that"): the same levels the Bubble app gives from 2.1. Every brawler
 * played in Ranked levels up with the player's wins, and its frame goes from
 * bronze to silver, gold and diamond.
 *
 * STEPS, BEYOND and the tiers must stay the app's own (Levels.kt): a brawler
 * that is gold on the phone cannot be silver here. The test holds the numbers.
 *
 * Client-safe and pure; the reads are in lib/brawler-levels-data.
 */

/** Wins for each level from 1. */
const STEPS = [1, 2, 3, 5, 8, 11, 15, 20, 25, 30, 38, 47, 57, 68, 80, 95, 112, 132, 155, 180];
/** Past the last of them every level takes this many more. */
const BEYOND = 30;

/**
 * How many days of a player's Ranked games per brawler the site keeps
 * (lib/aggregation prunes by it), and so how far back a level counts.
 */
export const RANKED_DAYS_KEPT = 180;

export type LevelTierId = 'bronze' | 'silver' | 'gold' | 'diamond';

export interface LevelTier {
  id: LevelTierId;
  /** The level it starts at. */
  from: number;
  /** English name, the key its translations are found by. */
  label: string;
  /** The metal from light to dark. */
  light: string;
  mid: string;
  dark: string;
}

export const LEVEL_TIERS: readonly LevelTier[] = [
  { id: 'bronze', from: 1, label: 'Bronze', light: '#F7C592', mid: '#C7773A', dark: '#6B3413' },
  { id: 'silver', from: 5, label: 'Silver', light: '#FFFFFF', mid: '#B4C2DA', dark: '#55648A' },
  { id: 'gold', from: 10, label: 'Gold', light: '#FFF6C8', mid: '#FFC22E', dark: '#A35C00' },
  { id: 'diamond', from: 15, label: 'Diamond', light: '#F2FDFF', mid: '#6FDDFF', dark: '#2467D8' },
];

export function winsFor(level: number): number {
  if (level <= 0) return 0;
  if (level <= STEPS.length) return STEPS[level - 1];
  return STEPS[STEPS.length - 1] + (level - STEPS.length) * BEYOND;
}

export function levelOf(wins: number): number {
  const top = STEPS[STEPS.length - 1];
  if (wins >= top) return STEPS.length + Math.floor((wins - top) / BEYOND);
  return STEPS.filter((s) => wins >= s).length;
}

/** The metal of a level, or null before the first win. */
export function tierOf(level: number): LevelTier | null {
  return [...LEVEL_TIERS].reverse().find((t) => level >= t.from) ?? null;
}

export interface BrawlerLevel {
  brawlerId: number;
  games: number;
  wins: number;
  level: number;
  tier: LevelTier;
  /** Wins the next level starts at, and how far along this one is, 0-1. */
  next: number;
  share: number;
}

/** Every brawler with a win, the highest level first. Counts of one brawler are added up. */
export function brawlerLevels(rows: readonly { brawlerId: number; games: number; wins: number }[]): BrawlerLevel[] {
  const sums = new Map<number, { games: number; wins: number }>();
  for (const r of rows) {
    const s = sums.get(r.brawlerId) ?? { games: 0, wins: 0 };
    s.games += r.games;
    s.wins += r.wins;
    sums.set(r.brawlerId, s);
  }
  return [...sums]
    .flatMap(([brawlerId, s]) => {
      const level = levelOf(s.wins);
      const tier = tierOf(level);
      if (!tier) return [];
      const from = winsFor(level);
      const next = winsFor(level + 1);
      return [{ brawlerId, ...s, level, tier, next, share: (s.wins - from) / (next - from) }];
    })
    .sort((a, b) => b.wins - a.wins || b.games - a.games || a.brawlerId - b.brawlerId);
}

// ------------------------------------------------------------------ the frame

const EDGE = '#050A1F';

/** The frame's outline in a 100 x 113 box, pulled in by `by`: round corners, or cut ones for diamond. */
function outline(by: number, cut: boolean): string {
  const l = 5 + by;
  const t = 8 + by;
  const r = 95 - by;
  const b = 98 - by;
  const n = (v: number) => String(Math.round(v * 100) / 100);
  if (cut) {
    const k = Math.max(0, 20 - by * 0.6);
    return `M${n(l + k)} ${n(t)}L${n(r - k)} ${n(t)}L${n(r)} ${n(t + k)}L${n(r)} ${n(b - k)}L${n(r - k)} ${n(b)}L${n(l + k)} ${n(b)}L${n(l)} ${n(b - k)}L${n(l)} ${n(t + k)}Z`;
  }
  const c = Math.max(0, 17 - by);
  const arc = (x: number, y: number) => `A${n(c)} ${n(c)} 0 0 1 ${n(x)} ${n(y)}`;
  return `M${n(l + c)} ${n(t)}L${n(r - c)} ${n(t)}${arc(r, t + c)}L${n(r)} ${n(b - c)}${arc(r - c, b)}L${n(l + c)} ${n(b)}${arc(l, b - c)}L${n(l)} ${n(t + c)}${arc(l + c, t)}Z`;
}

const THICK: Record<LevelTierId, number> = { bronze: 6.2, silver: 7.2, gold: 8, diamond: 8.5 };

/** Where the picture goes, in shares of the frame's width: inside the metal. */
export function frameHole(tier: LevelTier): { left: number; top: number; size: number; radius: number } {
  const by = THICK[tier.id] - 0.6;
  return { left: (5 + by) / 100, top: (8 + by) / 100, size: (90 - by * 2) / 100, radius: tier.id === 'diamond' ? 0.15 : 0.11 };
}

/** The middle of the frame's metal, for the light that runs over a Supporter's. */
export function frameRing(tier: LevelTier): { d: string; width: number } {
  return { d: outline(THICK[tier.id] / 2, tier.id === 'diamond'), width: THICK[tier.id] * 0.96 };
}

/**
 * One metal's frame as SVG (everything but the picture and the number), the
 * drawing of the app's LevelArt: bronze is a plain rim, silver has rivets and
 * a double line, gold heavy corners and a crown, diamond cut corners with a
 * gem in each. `key` keeps its gradients apart from the others on a page.
 */
export function frameMarkup(tier: LevelTier, key: string): string {
  const { id, light, mid, dark } = tier;
  const cut = id === 'diamond';
  const thick = THICK[id];
  const g = (name: string) => `url(#${key}-${name})`;
  const stop = (at: number, color: string, opacity = 1) => `<stop offset="${at}" stop-color="${color}"${opacity < 1 ? ` stop-opacity="${opacity}"` : ''}/>`;
  const out: string[] = [
    '<defs>',
    `<linearGradient id="${key}-metal" gradientUnits="userSpaceOnUse" x1="5" y1="8" x2="95" y2="98">${stop(0, light)}${stop(0.24, mid)}${stop(0.42, light)}${stop(0.56, mid)}${stop(0.84, dark)}${stop(1, mid)}</linearGradient>`,
    `<linearGradient id="${key}-bevel" gradientUnits="userSpaceOnUse" x1="0" y1="8" x2="0" y2="98">${stop(0, '#fff', 0.9)}${stop(0.5, '#fff', 0.2)}${stop(1, '#000', 0.35)}</linearGradient>`,
    `<linearGradient id="${key}-shield" gradientUnits="userSpaceOnUse" x1="0" y1="84.5" x2="0" y2="109">${stop(0, light)}${stop(0.45, mid)}${stop(1, dark)}</linearGradient>`,
  ];
  if (id === 'gold') {
    out.push(
      `<linearGradient id="${key}-crown" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="0" y2="15">${stop(0, light)}${stop(1, mid)}</linearGradient>`,
      `<linearGradient id="${key}-high" gradientUnits="userSpaceOnUse" x1="0" y1="5" x2="20" y2="30">${stop(0, light)}${stop(1, mid)}</linearGradient>`,
      `<linearGradient id="${key}-low" gradientUnits="userSpaceOnUse" x1="0" y1="5" x2="20" y2="30">${stop(0, mid)}${stop(1, dark)}</linearGradient>`,
    );
  }
  out.push('</defs>');
  const ring = outline(0, cut);
  const line = (d: string, width: number, color: string, opacity = 1) =>
    `<path d="${d}" fill="none" stroke="${color}" stroke-width="${width}" stroke-linejoin="round"${opacity < 1 ? ` stroke-opacity="${opacity}"` : ''}/>`;
  if (id === 'gold' || id === 'diamond') out.push(line(ring, 10, mid, 0.18), line(ring, 6.5, mid, 0.3));
  out.push(line(ring, 4, EDGE));
  out.push(`<path d="${ring}${outline(thick, cut)}" fill="${g('metal')}" fill-rule="evenodd"/>`);
  out.push(line(outline(1.1, cut), 1.8, g('bevel')));
  if (id === 'silver') out.push(line(outline(thick * 0.58, false), 1, dark, 0.6));
  out.push(line(outline(thick, cut), 2.2, EDGE), line(outline(thick + 1.6, cut), 1.4, '#000', 0.25));

  const corners = (at: number): [number, number][] => [
    [at, at + 3],
    [100 - at, at + 3],
    [at, 103 - at],
    [100 - at, 103 - at],
  ];
  if (id === 'silver') {
    for (const [x, y] of corners(11.5)) {
      out.push(`<circle cx="${x}" cy="${y}" r="3.6" fill="${EDGE}"/><circle cx="${x}" cy="${y}" r="2.7" fill="${mid}"/><circle cx="${x - 0.7}" cy="${y - 0.8}" r="1.3" fill="#fff"/>`);
    }
  }
  if (id === 'gold') {
    const bracket = 'M2.5 31L2.5 16Q2.5 5.5 13 5.5L28 5.5L23.5 13.5L15 13.5Q10.5 13.5 10.5 18L10.5 26.5Z';
    for (const right of [false, true]) {
      for (const low of [false, true]) {
        const turn = `translate(${right ? 100 : 0} ${low ? 106 : 0}) scale(${right ? -1 : 1} ${low ? -1 : 1})`;
        out.push(`<g transform="${turn}">${line(bracket, 2.6, EDGE)}<path d="${bracket}" fill="${g(low ? 'low' : 'high')}"/></g>`);
      }
    }
    const crown = 'M39.5 15L36.5 3.5L44 8.5L50 0.8L56 8.5L63.5 3.5L60.5 15Z';
    out.push(line(crown, 3.2, EDGE), `<path d="${crown}" fill="${g('crown')}"/><circle cx="50" cy="10.8" r="2.1" fill="#E0234A"/>`);
  }
  if (id === 'diamond') {
    const gem = (x: number, y: number, r: number) => {
      const at = (dx: number, dy: number) => `${Math.round((x + dx * r) * 100) / 100} ${Math.round((y + dy * r) * 100) / 100}`;
      const facet = (color: string, a: [number, number], b: [number, number]) => `<path d="M${at(0, 0)}L${at(...a)}L${at(...b)}Z" fill="${color}"/>`;
      out.push(
        line(`M${at(0, -1)}L${at(1, 0)}L${at(0, 1)}L${at(-1, 0)}Z`, Math.round(r * 42) / 100, EDGE),
        facet('#fff', [-1, 0], [0, -1]),
        facet(mid, [0, -1], [1, 0]),
        facet('#B98CFF', [1, 0], [0, 1]),
        facet(dark, [0, 1], [-1, 0]),
      );
    };
    for (const [x, y] of corners(12.5)) gem(x, y, 6.8);
    gem(50, 8.5, 8.5);
  }
  // The shield the number stands in, with a dark plate so it reads on every metal.
  const shield = 'M30 84.5L70 84.5L70 100L61 109L39 109L30 100Z';
  out.push(
    line(shield, 4.5, EDGE),
    `<path d="${shield}" fill="${g('shield')}"/>`,
    `<path d="M32.6 87.1L67.4 87.1L67.4 99L60 106.4L40 106.4L32.6 99Z" fill="${plate(dark)}"/>`,
  );
  return out.join('');
}

/** The metal's dark end, a third of the way out of night blue. */
function plate(dark: string): string {
  const of = (hex: string) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
  const [a, b] = [of(dark), of('#070B22')];
  return `#${a.map((v, i) => Math.round(v * 0.32 + b[i] * 0.68).toString(16).padStart(2, '0')).join('')}`;
}

/** The number's colour on its plate. */
export function levelInk(tier: LevelTier): string {
  return tier.id === 'bronze' ? tier.light : '#FFFFFF';
}

/** A frame as a picture of its own, for the share card. */
export function frameDataUri(tier: LevelTier): string {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="400" height="452" viewBox="0 0 100 113">${frameMarkup(tier, 'f')}</svg>`;
  return `data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}`;
}
