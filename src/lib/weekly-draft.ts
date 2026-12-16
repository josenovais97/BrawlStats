/**
 * Weekly Outdraft (Bubble 2.2, owner 2026-12-16): everyone drafts against the
 * Bubble on the same five maps from Monday to Sunday (UTC), and friends
 * compare their points. The first draft on a map is the one that counts.
 *
 * The Bubble has no luck here. Its bans and picks follow from the week, the
 * map and what it faces, so two players making the same picks meet the same
 * answers, and the site can play a draft again from the player's bans and
 * picks alone and count the points itself. The app plays the same game on the
 * phone: every line of the rules below is also in Outdraft.kt and Weekly.kt,
 * and `weekly-draft.test.ts` holds a played draft both sides must agree on.
 *
 * Client-safe and pure; the reads are in lib/weekly-draft-data.
 */

export const WEEKLY_MAPS = 5;
export const BANS = 3;
export const PICKS = 3;
/**
 * The Bubble bans three of the strongest this many, and picks one of its best
 * this many. Played out 2026-12-16 on four weeks of Mythic numbers: a player
 * who picks among the eight best rates of a map wins 47% of drafts, one who
 * picks anything 19%. From three it was 20% and 6%, no fun for anyone.
 */
const BAN_FROM = 7;
const PICK_FROM = 7;
/** As lib/draft-autopsy and the app: how far a lead in win rate moves the chance. */
const SPREAD = 2.5;

/** A week's numbers, frozen when the week starts: brawler ids, rates and edges in tenths of a percent. */
export interface WeeklyBoard {
  rank: string;
  maps: { m: string; k: string; pool: number[]; rate: number[] }[];
  ids: number[];
  /** `ids` against `ids`: what meeting the column's brawler does to the row's rate. */
  vs: number[][];
}

/** The Monday a moment's week starts on, YYYY-MM-DD, UTC. */
export function weekOf(now: Date = new Date()): string {
  const day = (now.getUTCDay() + 6) % 7;
  return new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - day)).toISOString().slice(0, 10);
}

export function addDays(day: string, n: number): string {
  return new Date(Date.parse(`${day}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10);
}

/** The running week, or the last one for a draft that was finished as it ended. */
export function isOpenWeek(week: unknown, now: Date = new Date()): week is string {
  return typeof week === 'string' && (week === weekOf(now) || week === weekOf(new Date(now.getTime() - 6 * 3_600_000)));
}

/** FNV-1a over the text's characters, mixed once more: the same number in Kotlin (Weekly.hash). */
export function hash(text: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 0x01000193);
  h ^= h >>> 16;
  h = Math.imul(h, 0x85ebca6b);
  h ^= h >>> 13;
  return h >>> 0;
}

/** Five maps for a week, of as many modes as there are, none of `last`'s while others are left. */
export function weeklyMaps<T extends { m: string; k: string }>(week: string, all: readonly T[], last: readonly string[] = []): T[] {
  const order = [...all].sort(
    (a, b) => Number(last.includes(a.k)) - Number(last.includes(b.k)) || hash(`${week}|${a.k}`) - hash(`${week}|${b.k}`) || (a.k < b.k ? -1 : 1),
  );
  const out: T[] = [];
  for (let most = 1; out.length < WEEKLY_MAPS && most <= WEEKLY_MAPS; most++) {
    for (const map of order) {
      if (out.length >= WEEKLY_MAPS) break;
      if (!out.includes(map) && out.filter((o) => o.m === map.m).length < most) out.push(map);
    }
  }
  return out;
}

// ------------------------------------------------------------------ the game

/** The player starts on the first map, the Bubble on the second, and so on. */
export const youFirst = (map: number) => map % 2 === 0;

/** Ranked's order: one pick, two, two, and the last one. True on the player's turn. */
export const order = (first: boolean) => [true, false, false, true, true, false].map((turn) => turn === first);

interface Numbers {
  rate: (id: number) => number;
  edge: (id: number, other: number) => number;
}

function numbers(board: WeeklyBoard, map: number): Numbers {
  const { pool, rate } = board.maps[map];
  const rates = new Map(pool.map((id, i) => [id, rate[i] / 1000]));
  const at = new Map(board.ids.map((id, i) => [id, i]));
  return {
    rate: (id) => rates.get(id) ?? 0.5,
    edge: (id, other) => {
      const [a, b] = [at.get(id), at.get(other)];
      return a === undefined || b === undefined ? 0 : board.vs[a][b] / 1000;
    },
  };
}

function side(n: Numbers, team: readonly number[], against: readonly number[]): number {
  if (team.length === 0) return 0.5;
  const worth = (id: number) => n.rate(id) + (against.length === 0 ? 0 : against.reduce((sum, o) => sum + n.edge(id, o), 0) / against.length);
  return team.reduce((sum, id) => sum + worth(id), 0) / team.length;
}

function chance(n: Numbers, mine: readonly number[], theirs: readonly number[]): number {
  const logit = (p: number) => {
    const c = Math.min(0.95, Math.max(0.05, p));
    return Math.log(c / (1 - c));
  };
  return 1 / (1 + Math.exp(-SPREAD * (logit(side(n, mine, theirs)) - logit(side(n, theirs, mine)))));
}

/** The Bubble's three bans on a map. Known from the start of the week, shown once the player has banned. */
export function bubbleBans(week: string, board: WeeklyBoard, map: number): number[] {
  const { pool, rate } = board.maps[map];
  const strongest = pool.map((id, i) => ({ id, rate: rate[i] })).sort((a, b) => b.rate - a.rate || a.id - b.id);
  return strongest
    .slice(0, BAN_FROM)
    .map(({ id }) => ({ id, h: hash(`${week}|${map}|ban|${id}`) }))
    .sort((a, b) => a.h - b.h || a.id - b.id)
    .slice(0, BANS)
    .map(({ id }) => id);
}

/** The Bubble's next pick: one of its best against what is on the board. */
function bubblePick(week: string, map: number, n: Numbers, own: readonly number[], foes: readonly number[], open: readonly number[]): number {
  const best = open
    // Whole millionths, so a last digit rounded another way on a phone cannot change the order.
    .map((id) => ({ id, c: Math.round(chance(n, [...own, id], foes) * 1e6) }))
    .sort((a, b) => b.c - a.c || a.id - b.id);
  return best[hash(`${week}|${map}|pick|${own.length}`) % Math.min(PICK_FROM, best.length)].id;
}

export interface PlayedDraft {
  /** The player's chance at the end in tenths of a percent: the map's points, 0-1000. */
  points: number;
  theirs: number[];
  banning: number[];
}

/** Plays a draft again from the player's bans and picks. Null when they are not a draft that could have happened. */
export function playDraft(week: string, board: WeeklyBoard, map: number, bans: readonly number[], picks: readonly number[]): PlayedDraft | null {
  const pool = board.maps[map]?.pool;
  if (!pool || bans.length !== BANS || picks.length !== PICKS) return null;
  if (new Set(bans).size !== BANS || !bans.every((id) => pool.includes(id))) return null;
  const n = numbers(board, map);
  const banning = bubbleBans(week, board, map);
  const gone = new Set([...bans, ...banning]);
  const mine: number[] = [];
  const theirs: number[] = [];
  for (const yours of order(youFirst(map))) {
    const open = pool.filter((id) => !gone.has(id));
    const id = yours ? picks[mine.length] : bubblePick(week, map, n, theirs, mine, open);
    if (!open.includes(id)) return null;
    (yours ? mine : theirs).push(id);
    gone.add(id);
  }
  return { points: Math.round(chance(n, mine, theirs) * 1000), theirs, banning };
}
