/**
 * Guess the brawler: one puzzle a day, five clues per guess.
 *
 * Pure logic, no I/O, so it can be tested without a database — the data layer
 * lives in `brawldle-data.ts` beside it. Everything here is a function of a
 * date string and two brawlers.
 *
 * The categories are deliberately limited to what the site can produce for the
 * WHOLE roster cheaply. Health, movement speed and attack range would all make
 * good clues and all live in the wiki infobox, which is fetched one page per
 * brawler — 107 requests to answer one guess. Rarity, class, release order,
 * tier and pick rate are all available in bulk from reads the site already
 * does, so a guess costs nothing new.
 */

export const RARITY_ORDER = [
  'Common',
  'Rare',
  'Super Rare',
  'Epic',
  'Mythic',
  'Legendary',
  'Ultra Legendary',
] as const;

export const TIER_ORDER = ['F', 'E', 'D', 'C', 'B', 'A', 'S'] as const;

export const MOVEMENT_SCALE = ['Very Slow', 'Slow', 'Normal', 'Fast', 'Very Fast'] as const;
export const RANGE_SCALE = ['Very Short', 'Short', 'Normal', 'Long', 'Very Long'] as const;
export const RELOAD_SCALE = ['Very Slow', 'Slow', 'Normal', 'Fast', 'Very Fast'] as const;

/** Everything a guess is judged on. */
export interface BrawldleBrawler {
  id: number;
  name: string;
  slug: string;
  imageUrl: string | null;
  rarity: string | null;
  /** The game's own rarity colour, so a tile can be tinted with it. */
  rarityColor: string | null;
  className: string | null;
  /** Tier from the live ranked list, or null when it has too few battles. */
  tier: string | null;
  /** Named tiers off the wiki infobox. Null when the page could not be read. */
  movement: string | null;
  range: string | null;
  reload: string | null;
}

export type Verdict = 'hit' | 'near' | 'miss';
export type Direction = 'up' | 'down' | null;

export interface Clue {
  key: 'rarity' | 'class' | 'movement' | 'range' | 'reload' | 'released' | 'tier';
  label: string;
  /** What the guess had, as shown to the player. */
  value: string;
  verdict: Verdict;
  /**
   * Which way the answer lies, for the ordered clues. `up` means the answer is
   * higher than the guess.
   *
   * Null on an exact hit and on the unordered clues, where an arrow would be
   * meaningless — there is no direction from Marksman to Tank.
   */
  direction: Direction;
  /**
   * Where the guess sits on its scale, for the ordered clues.
   *
   * Sent from here rather than re-derived in the browser so the board and the
   * judgement cannot disagree about what "Fast" means. It is what lets a tile
   * draw a five-step meter instead of printing a word: a player sees at a
   * glance that Fast is fourth of five, which is the actual information.
   */
  scale: { index: number; of: number } | null;
  /** The game's own colour for this value, where it has one. */
  color: string | null;
}

export interface GuessResult {
  brawler: BrawldleBrawler;
  correct: boolean;
  clues: Clue[];
}

/** Whole days since the epoch, from a YYYY-MM-DD string. */
export function dayIndex(date: string): number {
  const ms = Date.parse(`${date.slice(0, 10)}T00:00:00Z`);
  return Number.isFinite(ms) ? Math.floor(ms / 86_400_000) : 0;
}

/**
 * fmix32, the avalanche step from MurmurHead3.
 *
 * `brawlerOfDay` picks with a plain `dayIndex % length`, and reusing that here
 * would make the puzzle and the build-of-the-day post the same brawler on the
 * same day — the answer published in a carousel eight hours before the puzzle
 * resets. Mixing first decorrelates them.
 *
 * The same finaliser `snapshot-sample` needs, and for a related reason: the
 * low bits of a simple counter are too regular to slice directly.
 */
export function fmix32(input: number): number {
  let h = input >>> 0;
  h ^= h >>> 16;
  h = Math.imul(h, 0x85ebca6b) >>> 0;
  h ^= h >>> 13;
  h = Math.imul(h, 0xc2b2ae35) >>> 0;
  h ^= h >>> 16;
  return h >>> 0;
}

/**
 * The day's answer.
 *
 * A pure function of the date and the roster, so the page, the guess endpoint
 * and any future share card all reach the same brawler without sharing state —
 * the same reasoning as `brawlerOfDay`. Anything stateful would be a second
 * source of truth for one question.
 *
 * The roster must be sorted by id by the caller. Ordering by name would
 * reshuffle every future puzzle the first time the mirror renamed anything.
 */
export function answerFor(date: string, roster: BrawldleBrawler[]): BrawldleBrawler | null {
  if (roster.length === 0) return null;
  return roster[fmix32(dayIndex(date)) % roster.length];
}

function ordinal(list: readonly string[], value: string | null): number | null {
  if (!value) return null;
  const i = list.indexOf(value);
  return i === -1 ? null : i;
}

/**
 * An ordered clue: exact, one step away, or further.
 *
 * `near` at exactly one step is what makes the board readable. Without it a
 * player learns only "not this", and with a wider band the yellow stops
 * meaning anything.
 */
function ordered(
  key: Clue['key'],
  label: string,
  value: string,
  guess: number | null,
  answer: number | null,
  of: number,
  color: string | null = null,
): Clue {
  if (guess === null || answer === null) {
    // A brawler with too few battles has no tier, and a wiki page that could
    // not be read has no combat tiers. Saying so beats guessing at one, and
    // it can be neither a hit nor a near.
    return { key, label, value: value || '—', verdict: 'miss', direction: null, scale: null, color: null };
  }
  const scale = { index: guess, of };
  if (guess === answer) return { key, label, value, verdict: 'hit', direction: null, scale, color };
  return {
    key,
    label,
    value,
    verdict: Math.abs(guess - answer) === 1 ? 'near' : 'miss',
    direction: answer > guess ? 'up' : 'down',
    scale,
    color,
  };
}

/**
 * How close a release is before it counts as near.
 *
 * Brawler ids are assigned in release order, so the gap between two ids is
 * roughly how many brawlers shipped between them. Five is about half a year of
 * releases — close enough to be a useful nudge, far enough that it is not
 * nearly the answer.
 */
const RELEASE_NEAR = 5;

export function compareGuess(guess: BrawldleBrawler, answer: BrawldleBrawler): GuessResult {
  const rarity = ordered(
    'rarity',
    'Rarity',
    guess.rarity ?? '—',
    ordinal(RARITY_ORDER, guess.rarity),
    ordinal(RARITY_ORDER, answer.rarity),
    RARITY_ORDER.length,
    guess.rarityColor,
  );

  const className: Clue = {
    key: 'class',
    label: 'Class',
    value: guess.className ?? '—',
    // No arrow: there is no direction from Marksman to Tank, and drawing one
    // would invite a player to read an ordering that does not exist.
    verdict: guess.className && guess.className === answer.className ? 'hit' : 'miss',
    direction: null,
    scale: null,
    color: null,
  };

  const guessRank = guess.id;
  const answerRank = answer.id;
  const released: Clue = {
    key: 'released',
    label: 'Released',
    value: `#${guess.id - 16_000_000 + 1}`,
    verdict:
      guessRank === answerRank
        ? 'hit'
        : Math.abs(guessRank - answerRank) <= RELEASE_NEAR
          ? 'near'
          : 'miss',
    direction: guessRank === answerRank ? null : answerRank > guessRank ? 'up' : 'down',
    scale: null,
    color: null,
  };

  const tier = ordered(
    'tier',
    'Tier',
    guess.tier ?? 'Unranked',
    ordinal(TIER_ORDER, guess.tier),
    ordinal(TIER_ORDER, answer.tier),
    TIER_ORDER.length,
  );

  const movement = ordered(
    'movement',
    'Movement',
    guess.movement ?? '—',
    ordinal(MOVEMENT_SCALE, guess.movement),
    ordinal(MOVEMENT_SCALE, answer.movement),
    MOVEMENT_SCALE.length,
  );
  const range = ordered(
    'range',
    'Range',
    guess.range ?? '—',
    ordinal(RANGE_SCALE, guess.range),
    ordinal(RANGE_SCALE, answer.range),
    RANGE_SCALE.length,
  );
  const reload = ordered(
    'reload',
    'Reload',
    guess.reload ?? '—',
    ordinal(RELOAD_SCALE, guess.reload),
    ordinal(RELOAD_SCALE, answer.reload),
    RELOAD_SCALE.length,
  );

  /*
   * Order matters and is fixed: the board reads left to right and the share
   * grid is a row of squares in this same order, so a viewer comparing two
   * pasted grids is comparing the same columns.
   */
  return {
    brawler: guess,
    correct: guess.id === answer.id,
    clues: [rarity, className, movement, range, reload, released, tier],
  };
}

/** What the guesses so far say about the answer, one entry per clue. */
export interface Known {
  key: Clue['key'];
  /** The answer's own value, once it can only be one. */
  value: string | null;
  /** Otherwise what it still lies between, where the guesses have said anything. */
  from: string | null;
  to: string | null;
}

const SCALES: Partial<Record<Clue['key'], readonly string[]>> = {
  rarity: RARITY_ORDER,
  movement: MOVEMENT_SCALE,
  range: RANGE_SCALE,
  reload: RELOAD_SCALE,
  tier: TIER_ORDER,
};

/** The board's order, which the tiles and the "what you know" panel share. */
export const CLUE_KEYS: readonly Clue['key'][] = ['rarity', 'class', 'movement', 'range', 'reload', 'released', 'tier'];

/**
 * The clues added up (2026-12-10, owner: "fix daily challenge classic, it just
 * doesn't work"). Classic opened on an empty search box, with nothing to look
 * at, and nobody played it; the panel this feeds is the puzzle on screen, and
 * fills in with every guess. Only what the guesses already said: an arrow
 * bounds the answer, and one step away with an arrow is the answer itself.
 */
export function knownClues(results: GuessResult[], className: string | null = null): Known[] {
  return CLUE_KEYS.map((key) => {
    const clues = results.map((r) => r.clues.find((c) => c.key === key)).filter((c): c is Clue => c !== undefined);
    const hit = clues.find((c) => c.verdict === 'hit');
    if (hit) return { key, value: hit.value, from: null, to: null };
    if (key === 'class') return { key, value: className, from: null, to: null };
    const scale = SCALES[key];
    const at = (c: Clue) => (scale ? (c.scale?.index ?? null) : Number(c.value.replace('#', '')) || null);
    let low: number | null = null;
    let high: number | null = null;
    for (const c of clues) {
      const i = at(c);
      if (i === null || !c.direction) continue;
      // On a scale, "near" is exactly one step; a release is near within five.
      const reach = c.verdict === 'near' ? (scale ? 1 : RELEASE_NEAR) : null;
      if (c.direction === 'up') {
        low = Math.max(low ?? i + 1, i + 1);
        if (reach !== null) high = Math.min(high ?? i + reach, i + reach);
      } else {
        high = Math.min(high ?? i - 1, i - 1);
        if (reach !== null) low = Math.max(low ?? i - reach, i - reach);
      }
    }
    if (low === null && high === null) return { key, value: null, from: null, to: null };
    const top = scale ? scale.length - 1 : null;
    if (scale) low = Math.max(low ?? 0, 0);
    if (top !== null) high = Math.min(high ?? top, top);
    const name = (i: number | null) => (i === null ? null : scale ? (scale[i] ?? null) : `#${Math.max(1, i)}`);
    if (low !== null && low === high) return { key, value: name(low), from: null, to: null };
    return { key, value: null, from: name(low), to: name(high) };
  });
}

/** The emoji grid people paste into a chat. Order matches the board. */
export function shareGrid(results: GuessResult[], date: string): string {
  const square: Record<Verdict, string> = { hit: '🟩', near: '🟨', miss: '🟥' };
  const rows = results.map((r) => r.clues.map((c) => square[c.verdict]).join(''));
  const solved = results.length > 0 && results[results.length - 1].correct;
  const score = solved ? `${results.length}/∞` : 'X';
  return [`BrawlZone Daily ${date} — ${score}`, ...rows, 'brawlzone.net/daily-challenge'].join('\n');
}
