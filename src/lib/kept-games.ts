import { getBattleLog } from '@/lib/bs-api';
import { type BattleGame, battleFromLog } from '@/lib/bubble-battles';
import { isSupporterToken, tokenHash } from '@/lib/bubble-supporter';
import { isOptedOut } from '@/lib/opted-out';
import { BAD_STATES, purchaseVerdict } from '@/lib/play-purchase';
import { getPrisma } from '@/lib/prisma';
import type { RankedGame } from '@/lib/ranked-season';
import { getStoredBattles } from '@/lib/stats';

/**
 * Every game kept, for Bubble Supporters (2026-12-14, owner: "every game
 * kept").
 *
 * The game's own log holds a player's last 25 battles, and the phone keeps
 * what it is given for 100 days, so a long session, a few days away or a new
 * phone loses games. For a Supporter the server reads the log every twenty
 * minutes (deploy/bin/brawlzone-keep-games) and keeps every Ranked and trophy
 * game in Battle History's own shape, for good, readable from any phone that
 * holds the purchase.
 *
 * Who is kept: the tags apps 1.53 and later register with their Play purchase
 * token (POST /api/bubble/keep, badge or no badge), and every tag showing a
 * Supporter badge (older apps), so their games are already there when they
 * update. A tag the app has not mentioned for 45 days stops being read; what
 * was kept stays. As with the badge, the purchase is not checked with Google:
 * a forged registration costs a few rows of public game data.
 */

const QUIET_DAYS = 45;
/** The most games one read of the archive returns. */
export const PAGE = 300;

/** "20261210T095636.000Z" -> "2026-12-10T09:56:36.000Z", or null. */
export function battleIso(t: string): string | null {
  const m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})(\.\d+)?Z$/.exec(t);
  return m ? `${m[1]}-${m[2]}-${m[3]}T${m[4]}:${m[5]}:${m[6]}${m[7] ?? '.000'}Z` : null;
}

/** A kept game as it may be shown now: a player who opted out since loses their name. */
export function scrubbed(game: BattleGame, hidden: (tag: string) => boolean): BattleGame {
  const clean = (list: BattleGame['mine']) =>
    list.map((p) => {
      if (!p.t || !hidden(p.t)) return p;
      const rest = { ...p };
      delete rest.n;
      delete rest.t;
      return rest;
    });
  return { ...game, mine: clean(game.mine), foes: clean(game.foes) };
}

const named = (g: BattleGame) => g.mine.some((p) => p.n !== undefined);

/**
 * One game per battle time, the one with the players' names if either has
 * them. A log can hold the same time twice (2026-12-30), and one INSERT may
 * not touch a row twice: it failed, and with it everyone after that player.
 */
export function onePerTime(games: readonly BattleGame[]): BattleGame[] {
  const by = new Map<string, BattleGame>();
  for (const g of games) {
    const had = by.get(g.t);
    if (!had || (!named(had) && named(g))) by.set(g.t, g);
  }
  return [...by.values()];
}

const counted = (n: unknown): n is number => typeof n === 'number' && Number.isFinite(n) && n >= 0;

/**
 * A kept Ranked game as `tag` played it, on either side; null when they are
 * not in it (by tag: names change) or it was a draw. For Player Cards of
 * players the site does not follow, whose own log is only 25 battles.
 */
export function seenFrom(game: BattleGame, tag: string): RankedGame | null {
  if (game.kind !== 'R' || typeof game.win !== 'boolean') return null;
  const time = Date.parse(battleIso(game.t) ?? '');
  if (!Number.isFinite(time)) return null;
  const ours = game.mine.find((p) => p.t === tag);
  const me = ours ?? game.foes.find((p) => p.t === tag);
  if (!me) return null;
  const [side, other] = ours ? [game.mine, game.foes] : [game.foes, game.mine];
  const combat =
    counted(me.k) && counted(me.d) && counted(me.dm) && counted(me.h) && counted(game.s) && game.s > 0
      ? { kills: me.k, deaths: me.d, damage: me.dm, healing: me.h, seconds: game.s, star: me.star === 1 }
      : null;
  return {
    time,
    brawlerId: me.b,
    win: ours ? game.win : !game.win,
    mode: game.m ?? '',
    map: game.mk,
    allies: side.filter((p) => p !== me).map((p) => p.b),
    enemies: other.map((p) => p.b),
    combat,
  };
}

/**
 * Registers a Supporter's app: 'ok', 'bad' (no token, opted out) or 'denied'
 * (the tag is kept for another purchase the app used in the last 45 days, so
 * nobody can take over a Supporter's archive or giveaway prize).
 */
export async function registerKept(tag: string, token: unknown, name?: string | null): Promise<'ok' | 'bad' | 'denied'> {
  const prisma = getPrisma();
  if (!prisma || !isSupporterToken(token) || isOptedOut(tag)) return 'bad';
  const hash = tokenHash(token);
  const cleanName = typeof name === 'string' && name.trim() ? name.trim().slice(0, 40) : undefined;
  const row = await prisma.keptPlayer.findUnique({ where: { tag } });
  const quiet = Date.now() - QUIET_DAYS * 86_400_000;
  if (row && row.tokenHash !== hash && row.seenAt.getTime() > quiet) return 'denied';
  // Only a purchase Google does not refuse (lib/play-purchase; no key, no check).
  const verdict = await purchaseVerdict(token);
  if (verdict && BAD_STATES.includes(verdict)) {
    await prisma.keptPlayer.deleteMany({ where: { tag, tokenHash: hash } }).catch(() => undefined);
    return 'denied';
  }
  await prisma.keptPlayer.upsert({
    where: { tag },
    create: { tag, tokenHash: hash, name: cleanName ?? null },
    update: { tokenHash: hash, seenAt: new Date(), ...(cleanName ? { name: cleanName } : {}) },
  });
  return 'ok';
}

/** Whether this token is the one a kept tag (or its badge) was registered with. */
export async function tokenMatches(tag: string, token: unknown): Promise<boolean> {
  const prisma = getPrisma();
  if (!prisma || !isSupporterToken(token) || isOptedOut(tag)) return false;
  const hash = tokenHash(token);
  const [kept, badge] = await Promise.all([
    prisma.keptPlayer.findUnique({ where: { tag }, select: { tokenHash: true } }),
    prisma.bubbleSupporter.findUnique({ where: { tag }, select: { tokenHash: true } }),
  ]);
  return kept?.tokenHash === hash || badge?.tokenHash === hash;
}

/** Every tag whose games are kept now: registered apps heard from lately, and badges. */
export async function keptTags(): Promise<string[]> {
  const prisma = getPrisma();
  if (!prisma) return [];
  const since = new Date(Date.now() - QUIET_DAYS * 86_400_000);
  const [kept, badges] = await Promise.all([
    prisma.keptPlayer.findMany({ where: { seenAt: { gte: since } }, select: { tag: true, readAt: true }, orderBy: { readAt: { sort: 'asc', nulls: 'first' } } }),
    prisma.bubbleSupporter.findMany({ select: { tag: true } }),
  ]);
  return [...new Set([...kept.map((k) => k.tag), ...badges.map((b) => b.tag)])].filter((t) => !isOptedOut(t));
}

/** Which of these tags are kept (for the Battle History route, which has their live games in hand). */
export async function keptAmong(tags: readonly string[]): Promise<Set<string>> {
  const all = new Set(await keptTags());
  return new Set(tags.filter((t) => all.has(t)));
}

/** Adds games to a tag's archive. Of two copies of one game, the one with the players' names stays. Returns how many rows changed. */
export async function saveKept(tag: string, games: readonly BattleGame[]): Promise<number> {
  const prisma = getPrisma();
  if (!prisma || games.length === 0 || isOptedOut(tag)) return 0;
  const rows = onePerTime(games).flatMap((g) => {
    const at = battleIso(g.t);
    return at ? [{ t: g.t, at, named: named(g), game: g }] : [];
  });
  if (rows.length === 0) return 0;
  return prisma.$executeRaw`
    INSERT INTO kept_battles (tag, t, at, game)
    SELECT ${tag}, r->>'t', (r->>'at')::timestamptz, r->'game'
    FROM jsonb_array_elements(${JSON.stringify(rows)}::jsonb) r
    ON CONFLICT (tag, t) DO UPDATE SET game = EXCLUDED.game
    WHERE NOT jsonb_path_exists(kept_battles.game, '$.mine[*].n')
      AND jsonb_path_exists(EXCLUDED.game, '$.mine[*].n')
  `;
}

/** One read of a tag's log into the archive; the first time, the sampler's older Ranked games too. */
export async function keepOne(tag: string): Promise<{ added: number; error?: string }> {
  const prisma = getPrisma();
  if (!prisma) return { added: 0, error: 'no database' };
  const first = (await prisma.keptBattle.count({ where: { tag } })) === 0;
  let live: BattleGame[] = [];
  let error: string | undefined;
  try {
    const log = await getBattleLog(tag);
    live = log.items.map((e) => battleFromLog(e, tag, isOptedOut)).filter((g): g is BattleGame => g !== null);
  } catch (e) {
    error = e instanceof Error ? e.message : String(e);
  }
  const older = first ? await getStoredBattles(tag, 1000).catch(() => []) : [];
  const added = (await saveKept(tag, older)) + (await saveKept(tag, live));
  await prisma.keptPlayer.updateMany({ where: { tag }, data: { readAt: new Date() } });
  return { added, error };
}

/** The timer's run: every kept tag, one after the other. */
export async function keepAll(): Promise<{ tags: number; added: number; failed: number }> {
  let added = 0;
  let failed = 0;
  const tags = await keptTags();
  for (const tag of tags) {
    // One player's trouble is not the others': their games are only 25 deep.
    const r = await keepOne(tag).catch((e: unknown) => {
      console.error('[keep-games] a tag failed:', e instanceof Error ? e.message : e);
      return { added: 0, error: 'failed' };
    });
    added += r.added;
    if (r.error) failed++;
  }
  return { tags: tags.length, added, failed };
}

export interface KeptPage {
  games: BattleGame[];
  /** Whether there are older games than these. */
  more: boolean;
  /** How many games are kept in all, and the oldest one's time. */
  count: number;
  since: string | null;
}

/** A tag's kept games, newest first, older than `before` when given. */
export async function readKept(tag: string, before: string | null, limit = PAGE): Promise<KeptPage> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return { games: [], more: false, count: 0, since: null };
  const take = Math.min(Math.max(1, limit), PAGE);
  const [rows, count, oldest] = await Promise.all([
    prisma.keptBattle.findMany({
      where: { tag, ...(before ? { t: { lt: before } } : {}) },
      orderBy: { t: 'desc' },
      take: take + 1,
      select: { game: true },
    }),
    prisma.keptBattle.count({ where: { tag } }),
    prisma.keptBattle.findFirst({ where: { tag }, orderBy: { t: 'asc' }, select: { t: true } }),
  ]);
  return {
    games: rows.slice(0, take).map((r) => scrubbed(r.game as unknown as BattleGame, isOptedOut)),
    more: rows.length > take,
    count,
    since: oldest ? battleIso(oldest.t) : null,
  };
}

export interface WonPrize {
  giveaway: string;
  draw: number;
  prize: string;
  url: string;
  until: string;
}

/** Skins this Supporter won without an email: only for the purchase that entered them, until the claim window ends. */
export async function prizesFor(tag: string, token: unknown): Promise<WonPrize[]> {
  const prisma = getPrisma();
  if (!prisma || !isSupporterToken(token) || isOptedOut(tag)) return [];
  const rows = await prisma.giveawayPrize.findMany({
    where: { tag, tokenHash: tokenHash(token), until: { gt: new Date() } },
    orderBy: { createdAt: 'desc' },
  });
  const unseen = rows.filter((r) => !r.seenAt).map((r) => r.id);
  if (unseen.length) await prisma.giveawayPrize.updateMany({ where: { id: { in: unseen } }, data: { seenAt: new Date() } });
  return rows.map((r) => ({ giveaway: r.giveaway, draw: r.draw, prize: r.prize, url: r.url, until: r.until.toISOString() }));
}

/** The most kept games one Player Card reads: four weeks of a heavy player, twice over. */
const SEEN_LIMIT = 2000;

/**
 * Every decided Ranked game since `since` (epoch ms) that `tag` played in a
 * kept archive, from their side, one per game (owner, 2026-12-30: a friend the
 * site does not follow had a card from their last 25 battles, one good evening
 * set against four weeks of the Supporter they always play with). Read through
 * the (tag, at) index of the players kept now: an archive only grows while
 * its player is kept, so the window's games are all in theirs.
 */
export async function gamesSeenInKept(tag: string, since: number): Promise<RankedGame[]> {
  const prisma = getPrisma();
  if (!prisma || !tag || isOptedOut(tag)) return [];
  const rows = await prisma.$queryRaw<{ game: BattleGame }[]>`
    SELECT game FROM kept_battles
    WHERE tag IN (SELECT tag FROM kept_players) AND at >= ${new Date(since)}
      AND game->>'kind' = 'R'
      AND (jsonb_path_exists(game, '$.mine[*] ? (@.t == $t)', jsonb_build_object('t', ${tag}::text))
        OR jsonb_path_exists(game, '$.foes[*] ? (@.t == $t)', jsonb_build_object('t', ${tag}::text)))
    ORDER BY at DESC
    LIMIT ${SEEN_LIMIT}
  `;
  // Two Supporters in one game keep it twice: the copy with numbers stays.
  const byTime = new Map<number, RankedGame>();
  for (const { game } of rows) {
    const g = seenFrom(game, tag);
    if (!g) continue;
    const key = Math.round(g.time / 1000);
    if (!byTime.get(key)?.combat) byTime.set(key, g);
  }
  return [...byTime.values()];
}
