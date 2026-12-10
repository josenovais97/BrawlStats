import { BRAWLER_ID_BASE, STATS_HEAD, STATS_PER_PLAYER } from '@/lib/ranked-extras';
import { normalizeTag } from '@/lib/tags';
import type { BSBattleLogEntry, BSBattlePlayer } from '@/types/brawlstars';

/**
 * One game as the Bubble app's Battle History shows it (2026-12-10, owner:
 * "Battle History where you can see your games, as well your friends and also
 * the details and stats on those games, who was banned, damage, star players,
 * everything possible and detailed").
 *
 * Two sources, one shape. The battle log has everything, names and bans by
 * player included, but only the last 25 battles. The sampler's rows go back
 * about two weeks for a player it follows and keep the brawlers, the bans and
 * the scoreboard, not who the other five were. Pure, so it can be tested; the
 * route (api/bubble/battles) does the reading.
 */
export interface BattlePlayer {
  /** Brawler id. */
  b: number;
  /** Name and tag, from the live log only, and never for an opted-out player. */
  n?: string;
  t?: string;
  /** Rank tier (1-22) in a Ranked game; trophies on the ladder. */
  r?: number;
  /** The brawler this player banned. */
  x?: number;
  k?: number;
  d?: number;
  dm?: number;
  h?: number;
  /** Damage taken, and the mode's own number (goals, gems, zone time...). */
  tk?: number;
  v?: number;
  you?: 1;
  star?: 1;
}

export interface BattleGame {
  /** The battle log's own time, "20261210T095636.000Z": the game's key. */
  t: string;
  /** Ranked or the trophy ladder. */
  kind: 'R' | 'T';
  /** Won, lost, or null for a draw. */
  win: boolean | null;
  /** Showdown's placement. */
  place?: number;
  m: string | null;
  /** The map's English name, as the panel and the site key maps. */
  mk: string | null;
  /** Seconds. */
  s: number | null;
  /** Trophies won or lost, on the ladder. */
  tr?: number;
  /** What the players' `v` counts. */
  vt?: string;
  mine: BattlePlayer[];
  foes: BattlePlayer[];
  /** Brawler ids banned by each side; `both` when the sides are not known. */
  bans?: { mine: number[]; foes: number[]; both?: number[] };
}

const RANKED = new Set(['soloRanked', 'teamRanked']);
const unique = (ids: (number | undefined)[]) => [...new Set(ids.filter((id): id is number => typeof id === 'number'))];
const count = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) && v >= 0 ? Math.round(v) : undefined);

/** A game of the live battle log, or null for one that cannot be shown. */
export function battleFromLog(entry: BSBattleLogEntry, tag: string, hidden: (tag: string) => boolean): BattleGame | null {
  const { battle } = entry;
  const kind = RANKED.has(battle.type ?? '') ? 'R' : battle.type === 'ranked' ? 'T' : null;
  if (!kind) return null;
  const star = normalizeTag(battle.starPlayer?.tag ?? null);

  const player = (p: BSBattlePlayer): BattlePlayer | null => {
    if (!p.brawler?.id) return null;
    const who = normalizeTag(p.tag);
    const out: BattlePlayer = { b: p.brawler.id };
    if (who && !hidden(who)) Object.assign(out, { n: p.name, t: who });
    if (typeof p.brawler.trophies === 'number') out.r = p.brawler.trophies;
    if (p.bannedBrawler?.id) out.x = p.bannedBrawler.id;
    const s = p.stats;
    if (s) Object.assign(out, { k: count(s.kills), d: count(s.deaths), dm: count(s.damageDealt), h: count(s.healing), tk: count(s.damageTaken), v: count(s.modeStat?.value) });
    if (who === tag) out.you = 1;
    if (who && who === star) out.star = 1;
    return out;
  };
  const side = (team: BSBattlePlayer[]) => team.map(player).filter((p): p is BattlePlayer => p !== null);

  const teams = battle.teams ?? (battle.players ? battle.players.map((p) => [p]) : []);
  const own = teams.find((team) => team.some((p) => normalizeTag(p.tag) === tag));
  if (!own) return null;
  const mine = side(own);
  const foes = side(teams.filter((team) => team !== own).flat());
  // You first, then your team-mates.
  mine.sort((a, b) => (b.you ?? 0) - (a.you ?? 0));
  const place = typeof battle.rank === 'number' ? battle.rank : null;
  // Solo wins in the top four, duos and trios in the top half (the game's own rule).
  const half = own.length === 1 ? 4 : Math.floor(teams.length / 2);
  const win = place !== null ? place <= half : battle.result === 'victory' ? true : battle.result === 'defeat' ? false : battle.result === 'draw' ? null : undefined;
  if (win === undefined) return null;

  const game: BattleGame = {
    t: entry.battleTime,
    kind,
    win,
    m: entry.event?.mode ?? battle.mode ?? null,
    mk: entry.event?.map ?? null,
    s: count(battle.duration) || null,
    mine,
    foes,
  };
  if (place !== null) game.place = place;
  if (kind === 'T' && typeof battle.trophyChange === 'number') game.tr = battle.trophyChange;
  const type = teams.flat().find((p) => p.stats?.modeStat)?.stats?.modeStat?.type;
  if (type) game.vt = type;
  const bans = { mine: unique(mine.map((p) => p.x)), foes: unique(foes.map((p) => p.x)) };
  if (bans.mine.length + bans.foes.length > 0) game.bans = bans;
  return game;
}

/** A sampled game as `battle_team_samples` keeps it. */
export interface StoredBattle {
  battleKey: string;
  brawlerId: number;
  result: string;
  mode: string;
  mapName: string | null;
  allies: number[];
  enemies: number[];
  bans: number[] | null;
  lineup: number[] | null;
  lobbyRank: number | null;
}

/** A Ranked game from the sampler's own rows, or null when it has no teams. */
export function battleFromStored(row: StoredBattle): BattleGame | null {
  const t = row.battleKey.split(':')[0];
  if (!/^\d{8}T\d{6}\.\d{3}Z$/.test(t) || row.allies.length === 0 || row.enemies.length === 0) return null;
  const full = row.lineup?.length === STATS_HEAD + 6 * STATS_PER_PLAYER ? row.lineup : null;
  let mine: BattlePlayer[];
  let foes: BattlePlayer[];
  if (full) {
    const all: BattlePlayer[] = Array.from({ length: 6 }, (_unused, i) => {
      const at = STATS_HEAD + i * STATS_PER_PLAYER;
      return { b: full[at] + BRAWLER_ID_BASE, k: full[at + 1], d: full[at + 2], dm: full[at + 3], h: full[at + 4], ...(full[1] === i ? { star: 1 as const } : {}) };
    });
    mine = all.slice(0, 3);
    foes = all.slice(3);
    const you = mine.find((p) => p.b === row.brawlerId);
    if (you) you.you = 1;
    mine.sort((a, b) => (b.you ?? 0) - (a.you ?? 0));
  } else {
    mine = [{ b: row.brawlerId, you: 1 as const }, ...row.allies.map((b) => ({ b }))];
    foes = row.enemies.map((b) => ({ b }));
  }
  if (row.lobbyRank) for (const p of mine) if (p.you) p.r = row.lobbyRank;
  const game: BattleGame = {
    t,
    kind: 'R',
    win: row.result === 'victory' ? true : row.result === 'defeat' ? false : null,
    m: row.mode,
    mk: row.mapName,
    s: full?.[0] || null,
    mine,
    foes,
  };
  const bans = (row.bans ?? []).map((id) => id + BRAWLER_ID_BASE);
  // Written own team first: with all six there, the first three are yours.
  if (bans.length === 6) game.bans = { mine: unique(bans.slice(0, 3)), foes: unique(bans.slice(3)) };
  else if (bans.length > 0) game.bans = { mine: [], foes: [], both: unique(bans) };
  return game;
}

/** Newest first, each game once, the live log's copy before the stored one. */
export function mergeBattles(live: BattleGame[], stored: BattleGame[], max: number): BattleGame[] {
  const by = new Map(stored.map((g) => [g.t, g]));
  for (const g of live) by.set(g.t, g);
  return [...by.values()].sort((a, b) => (a.t < b.t ? 1 : -1)).slice(0, max);
}
