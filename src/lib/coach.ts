import { draftChance } from '@/lib/draft-autopsy';
import type { CounterScore, MapForm } from '@/lib/stats';

/**
 * The coach (Bubble 1.51, owner 2026-12-10: "on battle history i would add
 * like a coach, if you picked this you could have won since its stronger or
 * counters").
 *
 * Reads one finished 3v3 and answers what the player could have picked
 * instead, from the brawlers they own: the draft's chance with each swap, and
 * why it is better (stronger on the map, beats one of their picks, plays well
 * beside a team-mate). The words are the app's; this is numbers only.
 *
 * Nothing here reads data, so it can be tested: see `lib/coach-data`.
 */

/** A game as the app sends it. The player's own brawler comes first in `mine`. */
export interface CoachGame {
  map: string;
  /** The lobby's rank tier, 1-22, or 0 for a trophy game. */
  tier: number;
  mine: number[];
  theirs: number[];
  bans: number[];
}

export interface CoachReads {
  mapForm: Map<number, MapForm>;
  overall: Map<number, number>;
  /** Every brawler against a line-up. */
  against: (ids: number[]) => Map<number, CounterScore>;
  /** Every brawler beside a line-up. */
  beside: (ids: number[]) => Map<number, CounterScore>;
}

export interface CoachEdge {
  id: number;
  /** Points of win rate, e.g. 6.2. */
  edge: number;
}

export interface CoachPick {
  id: number;
  /** The draft's chance with this brawler in the player's place, 0-100. */
  chance: number;
  /** Its win rate on this map, 0-100, or null when the map has too few games of it. */
  map: number | null;
  /** The enemy picks it does best against, best first. */
  beats: CoachEdge[];
  /** The team-mate it plays best beside. */
  with: CoachEdge | null;
}

export interface CoachRead {
  /** The draft as it was, 0-100. */
  chance: number;
  /** The player's own pick, the same way. */
  pick: CoachPick;
  /** The enemy pick that was hardest on it. */
  hard: CoachEdge | null;
  /** Better picks the player had, best first. Empty when theirs was as good as any. */
  better: CoachPick[];
  /** The enemy pick worth banning: strong here, or strong against this team. */
  ban: CoachEdge | null;
}

/** Points the draft has to gain before a swap is worth naming. */
const MIN_GAIN = 3;
/** Points a matchup has to be worth before it is given as a reason. */
const MIN_REASON = 1.5;
const MIN_BAN = 3;
/** Pulls a thin matchup toward nothing: at this many games half of it is believed. */
const PAIR_PRIOR = 80;
const MIN_PAIR_GAMES = 40;
const MIN_MAP_GAMES = 30;
const MAX_PICKS = 3;

const one = (n: number) => Math.round(n * 10) / 10;

/** A matchup believed only as far as its games carry it. */
function shrink(s: CounterScore | undefined): number {
  if (!s || s.decidedSampleSize < MIN_PAIR_GAMES) return 0;
  return s.edge * (s.decidedSampleSize / (s.decidedSampleSize + PAIR_PRIOR));
}

/** The same scores with every edge shrunk, so the best of eighty is not the luckiest of eighty. */
function steady(scores: Map<number, CounterScore>): Map<number, CounterScore> {
  return new Map([...scores].map(([id, s]) => [id, { ...s, edge: shrink(s) }]));
}

export function coachGame(game: CoachGame, reads: CoachReads, owned: Set<number> | null): CoachRead | null {
  const [me, ...mates] = game.mine;
  if (me === undefined || mates.length !== 2 || game.theirs.length !== 3) return null;

  const counters = steady(reads.against(game.theirs));
  const chanceWith = (id: number): number | null => {
    const myIds = [id, ...mates];
    const read = draftChance({
      myIds,
      theirIds: game.theirs,
      mapForm: reads.mapForm,
      overall: reads.overall,
      counters,
      countered: steady(reads.against(myIds)),
    });
    return read ? read.chance * 100 : null;
  };

  const now = chanceWith(me);
  if (now === null) return null;

  // Each matchup on its own, for the reasons.
  const versus = game.theirs.map((id) => [id, steady(reads.against([id]))] as const);
  const beside = mates.map((id) => [id, steady(reads.beside([id]))] as const);
  const edges = (of: readonly (readonly [number, Map<number, CounterScore>])[], id: number): CoachEdge[] =>
    of.map(([other, scores]) => ({ id: other, edge: one((scores.get(id)?.edge ?? 0) * 100) })).sort((a, b) => b.edge - a.edge);
  const onMap = (id: number) => {
    const form = reads.mapForm.get(id);
    return form && form.battles >= MIN_MAP_GAMES ? one(form.adjusted * 100) : null;
  };
  const pickOf = (id: number, chance: number): CoachPick => {
    const friend = edges(beside, id)[0];
    return {
      id,
      chance: one(chance),
      map: onMap(id),
      beats: edges(versus, id).filter((e) => e.edge >= MIN_REASON),
      with: friend && friend.edge >= MIN_REASON ? friend : null,
    };
  };

  const taken = new Set([...game.mine, ...game.theirs, ...game.bans]);
  const pool = new Set<number>([...reads.mapForm.keys(), ...reads.overall.keys()]);
  const better = [...pool]
    .filter((id) => !taken.has(id) && (owned === null || owned.has(id)))
    // A brawler nobody has a number for on this map is a guess, not advice.
    .filter((id) => onMap(id) !== null)
    .flatMap((id) => {
      const chance = chanceWith(id);
      if (chance === null || chance - now < MIN_GAIN) return [];
      // How it plays beside the team orders the list; the chance does not know it.
      const fit = beside.reduce((sum, [, scores]) => sum + (scores.get(id)?.edge ?? 0), 0) * 100;
      return [{ id, chance, order: chance + fit / 2 }];
    })
    .sort((a, b) => b.order - a.order)
    .map((c) => pickOf(c.id, c.chance))
    // A better chance with no reason to show for it would be an answer without a why.
    .filter((p) => p.beats.length > 0 || p.with !== null || (p.map !== null && p.map > (onMap(me) ?? 50)))
    .slice(0, MAX_PICKS)
    .sort((a, b) => b.chance - a.chance);

  const worst = edges(versus, me).at(-1);
  const facing = steady(reads.against(game.mine));
  const ban = game.theirs
    .map((id) => {
      const rate = reads.mapForm.get(id)?.adjusted ?? reads.overall.get(id) ?? 0.5;
      return { id, edge: one((rate - 0.5 + (facing.get(id)?.edge ?? 0)) * 100) };
    })
    .sort((a, b) => b.edge - a.edge)[0];

  return {
    chance: one(now),
    pick: pickOf(me, now),
    hard: worst && worst.edge <= -MIN_REASON ? { id: worst.id, edge: worst.edge } : null,
    better,
    ban: ban && ban.edge >= MIN_BAN ? ban : null,
  };
}

/** One brawler tried in a lost draft, for the app's Redraft (2.2). */
export interface RedraftTry {
  id: number;
  /** The draft's chance with it in that place, 0-100. */
  c: number;
  /** Its win rate on the map, 0-100, or null when the map has too few games of it. */
  m: number | null;
  /** The enemy picks it does well against, best first. */
  b: number[];
}

export interface RedraftRead {
  /** The draft as it was, 0-100: the coach's own number. */
  chance: number;
  /** For each of the player's three, in the game's order: every brawler that could have stood there. */
  slots: { id: number; m: number | null; tries: RedraftTry[] }[];
}

/**
 * "Redraft a loss" (Bubble 2.2, owner 2026-12-16): the same draft with one of
 * the player's three swapped, for every brawler that was neither banned nor
 * taken. The player's own place takes only brawlers they own (`owned`); a
 * team-mate's could have been anyone's. The numbers are the coach's, so a
 * swap here reads the same as the coach's advice on it.
 */
export function redraftGame(game: CoachGame, reads: CoachReads, owned: Set<number> | null): RedraftRead | null {
  if (game.mine.length !== 3 || game.theirs.length !== 3) return null;
  const counters = steady(reads.against(game.theirs));
  const chanceOf = (myIds: number[]): number | null => {
    const read = draftChance({ myIds, theirIds: game.theirs, mapForm: reads.mapForm, overall: reads.overall, counters, countered: steady(reads.against(myIds)) });
    return read ? one(read.chance * 100) : null;
  };
  const chance = chanceOf(game.mine);
  if (chance === null) return null;

  const versus = game.theirs.map((id) => [id, steady(reads.against([id]))] as const);
  const beats = (id: number) =>
    versus
      .map(([other, scores]) => ({ other, edge: (scores.get(id)?.edge ?? 0) * 100 }))
      .filter((e) => e.edge >= MIN_REASON)
      .sort((a, b) => b.edge - a.edge)
      .map((e) => e.other);
  const onMap = (id: number) => {
    const form = reads.mapForm.get(id);
    return form && form.battles >= MIN_MAP_GAMES ? one(form.adjusted * 100) : null;
  };

  const taken = new Set([...game.mine, ...game.theirs, ...game.bans]);
  const pool = [...new Set<number>([...reads.mapForm.keys(), ...reads.overall.keys()])].filter((id) => !taken.has(id));
  return {
    chance,
    slots: game.mine.map((was, i) => ({
      id: was,
      m: onMap(was),
      tries: pool
        .filter((id) => i > 0 || owned === null || owned.has(id))
        .flatMap((id) => {
          const c = chanceOf(game.mine.map((x, j) => (j === i ? id : x)));
          return c === null ? [] : [{ id, c, m: onMap(id), b: beats(id) }];
        })
        .sort((a, b) => b.c - a.c || a.id - b.id),
    })),
  };
}

const ID = 16_000_000;

/**
 * `map~tier~mine~theirs~bans`, brawlers as their id less 16,000,000:
 * "Belle's Rock~16~4,11,37~2,60,9~0,71". Null for anything else.
 */
export function parseCoachGame(raw: string): CoachGame | null {
  const parts = raw.split('~');
  if (parts.length !== 5 || raw.length > 160) return null;
  const [map, tierRaw, mineRaw, theirsRaw, bansRaw] = parts;
  const ids = (text: string): number[] | null => {
    if (!text) return [];
    const out = text.split(',').map(Number);
    return out.every((n) => Number.isInteger(n) && n >= 0 && n < 1_000) ? out.map((n) => ID + n) : null;
  };
  const tier = Number(tierRaw);
  const mine = ids(mineRaw);
  const theirs = ids(theirsRaw);
  const bans = ids(bansRaw);
  if (!map || !Number.isInteger(tier) || tier < 0 || tier > 22) return null;
  if (!mine || !theirs || !bans || mine.length !== 3 || theirs.length !== 3 || bans.length > 12) return null;
  return { map, tier, mine, theirs, bans };
}
