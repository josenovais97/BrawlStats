/**
 * The Bubble draft reader's board (app 2.4, DraftReader): what the app read
 * off the screen, merged into the panel's Draft tab.
 *
 * The app sends its whole reading every time (window.__bzReader): six bans
 * (our team's three, then theirs), our three cards, their three, which of
 * ours is the player's own, and the mode and map when the plate was
 * recognised. A slot the app is not sure of comes as null, never as a guess.
 *
 * The board keeps what the player entered by hand. Only what the reader
 * itself put there is replaced by its next reading, and a new draft (the
 * app's draft number moved on) starts from an empty board.
 */

export interface ReaderPayload {
  v: number;
  /** One per reader run (the bubble starting): draft numbers start again with it. */
  run: string;
  /** locked | off | consent | stopped | preparing | waiting | draft */
  status: string;
  /** Goes up by one for every new draft the app sees. */
  draft: number;
  seq: number;
  bans: (number | null)[];
  allies: (number | null)[];
  enemies: (number | null)[];
  /** Which of `allies` is the player's own card. */
  self: number | null;
  mode: string | null;
  map: string | null;
  /** Some slots are under the panel or the bubble right now. */
  covered: boolean;
  /** Reference art built, 0-100. */
  progress: number;
  /** Only Brawl Stars is shared: the panel never covers anything. */
  app: boolean;
}

export interface ReaderInfo {
  supported: boolean;
  allowed: boolean;
  on: boolean;
  status: string;
  progress?: number;
}

export interface Board {
  bans: number[];
  allies: number[];
  enemies: number[];
  mine: number | null;
}

/** What the reader put on the board last time, so the next reading can replace exactly that. */
export interface ReadPart {
  /** run:draft */
  draft: string;
  bans: number[];
  allies: number[];
  enemies: number[];
  mine: number | null;
}

export const BOARD_LIMITS = { bans: 6, allies: 2, enemies: 3 } as const;

const isId = (v: unknown): v is number => typeof v === 'number' && Number.isInteger(v) && v >= 16_000_000 && v <= 16_999_999;

/** A payload as the app sent it, or null when it is not one. */
export function parsePayload(raw: unknown): ReaderPayload | null {
  if (!raw || typeof raw !== 'object') return null;
  const p = raw as Record<string, unknown>;
  if (typeof p.draft !== 'number' || typeof p.status !== 'string') return null;
  const ids = (v: unknown, n: number) => {
    const a = Array.isArray(v) ? v : [];
    return Array.from({ length: n }, (_, i) => (isId(a[i]) ? (a[i] as number) : null));
  };
  return {
    v: typeof p.v === 'number' ? p.v : 1,
    run: typeof p.run === 'string' ? p.run : '',
    status: p.status,
    draft: p.draft,
    seq: typeof p.seq === 'number' ? p.seq : 0,
    bans: ids(p.bans, 6),
    allies: ids(p.allies, 3),
    enemies: ids(p.enemies, 3),
    self: typeof p.self === 'number' && p.self >= 0 && p.self <= 2 ? p.self : null,
    mode: typeof p.mode === 'string' && p.mode ? p.mode : null,
    map: typeof p.map === 'string' && p.map ? p.map : null,
    covered: p.covered === true,
    progress: typeof p.progress === 'number' ? p.progress : 0,
    app: p.app === true,
  };
}

/** The reading, as board strips, without what the player took off the board. */
export function readPart(p: ReaderPayload, rejected: ReadonlySet<number> = new Set()): ReadPart {
  const dedupe = (a: (number | null)[]) => [...new Set(a.filter(isId).filter((id) => !rejected.has(id)))];
  const own = p.self !== null ? p.allies[p.self] ?? null : null;
  const mine = own !== null && !rejected.has(own) ? own : null;
  return {
    draft: `${p.run}:${p.draft}`,
    bans: dedupe(p.bans),
    // Teammates: our cards other than the player's own. With the own card
    // unknown, all of them (the board shows two, so at most two).
    allies: dedupe(p.allies.filter((_, i) => i !== p.self)),
    enemies: dedupe(p.enemies),
    mine,
  };
}

/**
 * The board after a reading. `before` is what the reader contributed last
 * time (null when nothing yet); a different draft number empties the board.
 */
export function mergeReading(
  board: Board,
  before: ReadPart | null,
  p: ReaderPayload,
  rejected: ReadonlySet<number> = new Set(),
): { board: Board; part: ReadPart; reset: boolean } {
  const part = readPart(p, rejected);
  // No draft seen yet in this run: nothing read, and the board (maybe the last
  // match's, restored) stays as it is.
  if (p.draft === 0) return { board, part: before ?? part, reset: false };
  // A new draft; or the first reading this board has seen, which must not mix
  // with whatever an older match left on it.
  const reset = before === null || before.draft !== part.draft;
  const base: Board = reset ? { bans: [], allies: [], enemies: [], mine: null } : board;
  const prev = reset || before === null ? null : before;

  const read = new Set([...part.bans, ...part.allies, ...part.enemies, ...(part.mine !== null ? [part.mine] : [])]);
  // What the player entered by hand: everything not from the last reading,
  // and nothing the screen now shows somewhere else.
  const hand = (strip: 'bans' | 'allies' | 'enemies') => {
    const fromReader = new Set(prev?.[strip] ?? []);
    return base[strip].filter((id) => !fromReader.has(id) && !read.has(id));
  };
  const strip = (s: 'bans' | 'allies' | 'enemies') => [...part[s], ...hand(s)].slice(0, BOARD_LIMITS[s]);

  const handMine = base.mine !== null && base.mine !== prev?.mine && !read.has(base.mine) ? base.mine : null;
  const next: Board = {
    bans: strip('bans'),
    allies: strip('allies'),
    enemies: strip('enemies'),
    mine: part.mine ?? handMine,
  };
  return { board: next, part, reset };
}

/**
 * Which reader slot a brawler entered by hand corrects, so the app can learn
 * it: only when exactly one slot of that strip is unread. Two unread slots
 * and the brawler could belong to either, and learning the wrong one would
 * make every later read worse.
 */
export function correctedSlot(
  p: ReaderPayload | null,
  strip: 'bans' | 'allies' | 'enemies',
  rejected: ReadonlySet<number> = new Set(),
): number | null {
  if (!p || p.status !== 'draft') return null;
  // Which of our cards is the player's own must be known, or a teammate could be learned as them.
  if (strip === 'allies' && p.self === null) return null;
  const slots = p[strip];
  // Open: unread, or read as a brawler the player took off the board.
  const open = slots
    .map((id, i) => ((id === null || rejected.has(id)) && !(strip === 'allies' && i === p.self) ? i : -1))
    .filter((i) => i >= 0);
  return open.length === 1 ? open[0] : null;
}
