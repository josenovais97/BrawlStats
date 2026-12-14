import 'server-only';

import { createHash } from 'node:crypto';

import { playerIconUrl } from '@/lib/brawlapi';
import { getPlayer } from '@/lib/bs-api';
import { isOptedOut } from '@/lib/opted-out';
import { BAD_STATES, purchaseVerdict } from '@/lib/play-purchase';
import { getPrisma } from '@/lib/prisma';
import { slugBase, slugCandidate } from '@/lib/profile-slug';
import { SITE_URL } from '@/lib/site';
import { type SupporterStatus, isSupporterStatus } from '@/lib/supporter-status';
import { type SupporterTheme, isSupporterTheme } from '@/lib/supporter-theme';

/**
 * Bubble Supporter badges (app 1.47, 2026-11-30).
 *
 * The purchase itself lives on the phone and with Google Play. A supporter's
 * app tells us its player tag (unless the "Show my Supporter badge" switch is
 * off) so their friends' apps can show it: a gold name in the Squad tab, and
 * the three supporter-only reactions in the squad feed.
 *
 * The app sends the Play purchase token with it and only its SHA-256 is kept.
 * Taking a badge down needs the same token, so nobody else can switch a real
 * supporter off. Putting one up is not checked with Google: the worst a
 * forged request can do is give someone a gold name, which is not worth a
 * Play Developer API key on the box.
 */

/** Play purchase tokens are long opaque strings; the test build sends a short stand-in. */
const TOKEN = /^[A-Za-z0-9._:-]{2,1000}$/;

/** A ring's id in the app (Rings.kt). The app ignores one it does not know, so only the shape is checked. */
const RING = /^[a-z]{2,16}$/;

export function isRingId(value: unknown): value is string {
  return typeof value === 'string' && RING.test(value);
}

export function isSupporterToken(value: unknown): value is string {
  return typeof value === 'string' && TOKEN.test(value);
}

/** What is kept of a purchase token: its SHA-256, never the token. */
export function tokenHash(token: string): string {
  return createHash('sha256').update(token).digest('hex');
}

/**
 * Puts the badge up (`on`) or takes it down. 'denied': down with a token that
 * did not put it up. `status` (1.47, 2026-12-02) goes up with the badge: a
 * key of lib/supporter-status, null for none, undefined to leave it as it is.
 * `cover` likewise: the brawler id on the profile cover, null for the
 * trophy main; `theme`, the profile's colour (lib/supporter-theme), null for
 * gold; and `ring` (1.51), the ring on their bubble, null for none.
 */
export async function setSupporter(
  tag: string,
  token: string,
  on: boolean,
  status?: SupporterStatus | null,
  cover?: number | null,
  theme?: SupporterTheme | null,
  ring?: string | null,
): Promise<'ok' | 'bad' | 'denied'> {
  const prisma = getPrisma();
  if (!prisma || !isSupporterToken(token)) return 'bad';
  if (isOptedOut(tag)) return 'bad';
  const tokenHashed = tokenHash(token);
  if (on) {
    // Google's word on the purchase, once the key is set (lib/play-purchase):
    // a made-up, refunded or unpaid one puts no badge up, and takes its own down.
    const verdict = await purchaseVerdict(token);
    if (verdict && BAD_STATES.includes(verdict)) {
      await prisma.bubbleSupporter.deleteMany({ where: { tag, tokenHash: tokenHashed } }).catch(() => undefined);
      return 'denied';
    }
    await prisma.bubbleSupporter.upsert({
      where: { tag },
      create: { tag, tokenHash: tokenHashed, status: status ?? null, cover: cover ?? null, theme: theme ?? null, ring: ring ?? null },
      update: {
        tokenHash: tokenHashed,
        ...(status === undefined ? {} : { status }),
        ...(cover === undefined ? {} : { cover }),
        ...(theme === undefined ? {} : { theme }),
        ...(ring === undefined ? {} : { ring }),
      },
    });
    return 'ok';
  }
  const row = await prisma.bubbleSupporter.findUnique({ where: { tag } });
  if (!row) return 'ok';
  if (row.tokenHash !== tokenHashed) return 'denied';
  await prisma.bubbleSupporter.delete({ where: { tag } }).catch(() => undefined);
  return 'ok';
}

/** Which of these tags show a Supporter badge. */
export async function supporterTags(tags: readonly string[]): Promise<Set<string>> {
  const prisma = getPrisma();
  const wanted = [...new Set(tags)].filter((t) => !isOptedOut(t));
  if (!prisma || wanted.length === 0) return new Set();
  const rows = await prisma.bubbleSupporter.findMany({ where: { tag: { in: wanted } }, select: { tag: true } });
  return new Set(rows.map((r) => r.tag));
}

export async function isSupporter(tag: string): Promise<boolean> {
  return (await supporterTags([tag])).has(tag);
}

export interface SupporterProfile {
  /** When the badge went up. A badge switched off and on again starts over. */
  since: Date;
  status: SupporterStatus | null;
  /** The brawler picked for the cover, or null for the trophy main. */
  cover: number | null;
  /** The short link's name (brawlzone.net/u/<slug>), once made. */
  slug: string | null;
  /** The profile's colour, gold unless picked. */
  theme: SupporterTheme;
  /** The ring on their bubble, or null: no ring, or an app before 1.51. */
  ring: string | null;
}

/**
 * The gold profile's details (2026-12-02), or null for a tag without a badge:
 * "Supporter since Dec 2026" and the status line.
 */
export async function supporterProfile(tag: string): Promise<SupporterProfile | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const row = await prisma.bubbleSupporter.findUnique({
    where: { tag },
    select: { createdAt: true, status: true, cover: true, slug: true, theme: true, ring: true },
  });
  if (!row) return null;
  return {
    since: row.createdAt,
    status: isSupporterStatus(row.status) ? row.status : null,
    cover: row.cover,
    slug: row.slug,
    theme: isSupporterTheme(row.theme) ? row.theme : 'gold',
    ring: row.ring,
  };
}

/** The short profile link, full. */
export function shortLink(slug: string): string {
  return `${SITE_URL}/u/${slug}`;
}

/**
 * Gives a supporter their short link if they have none yet (2026-12-02), from
 * the in-game name (lib/profile-slug); the name is looked up when not given.
 * Kept once made, even if the name changes, so a shared link never breaks.
 * Null for a tag without a badge, or when the name cannot be had right now.
 */
export async function ensureSlug(tag: string, name?: string): Promise<string | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const row = await prisma.bubbleSupporter.findUnique({ where: { tag }, select: { slug: true } });
  if (!row) return null;
  if (row.slug) return row.slug;
  const known =
    name ??
    (await prisma.playerName.findUnique({ where: { tag }, select: { name: true } }))?.name ??
    (await getPlayer(tag).catch(() => null))?.name;
  if (!known) return null;
  const base = slugBase(known, tag);
  for (let n = 1; n <= 50; n++) {
    const slug = slugCandidate(base, n);
    const taken = await prisma.bubbleSupporter.findUnique({ where: { slug }, select: { tag: true } });
    if (taken) continue;
    // The unique index settles a race between two badges going up at once.
    const saved = await prisma.bubbleSupporter
      .update({ where: { tag }, data: { slug } })
      .then(() => true)
      .catch(() => false);
    if (saved) return slug;
  }
  return null;
}

/** Whose short link this is, or null. */
export async function tagForSlug(slug: string): Promise<string | null> {
  const prisma = getPrisma();
  if (!prisma) return null;
  const row = await prisma.bubbleSupporter.findUnique({ where: { slug }, select: { tag: true } });
  return row && !isOptedOut(row.tag) ? row.tag : null;
}

export interface WallEntry {
  tag: string;
  name: string;
  icon: string;
  since: string;
}

const WALL_TTL_MS = 10 * 60_000;
const WALL_MAX = 300;
/** Names the wall may look up live per rebuild, for supporters whose profile was never opened here. */
const WALL_LOOKUPS = 10;
let wall: { at: number; entries: WallEntry[]; count: number } | null = null;

/**
 * The Supporter wall (app 1.47, 2026-12-02): every supporter whose badge is
 * up, newest first, with the name and icon from the name search's list
 * (player_names) or, for a few at a time, a live lookup. Rebuilt every ten
 * minutes at most.
 */
export async function supporterWall(): Promise<{ count: number; entries: WallEntry[] }> {
  if (wall && Date.now() - wall.at < WALL_TTL_MS) return wall;
  const prisma = getPrisma();
  if (!prisma) return { count: 0, entries: [] };
  const rows = (
    await prisma.bubbleSupporter.findMany({ select: { tag: true, createdAt: true }, orderBy: { createdAt: 'desc' } })
  ).filter((r) => !isOptedOut(r.tag));
  const shown = rows.slice(0, WALL_MAX);
  const names = new Map(
    (
      await prisma.playerName.findMany({
        where: { tag: { in: shown.map((r) => r.tag) } },
        select: { tag: true, name: true, iconId: true },
      })
    ).map((n) => [n.tag, n]),
  );
  let lookups = 0;
  const entries: WallEntry[] = [];
  for (const r of shown) {
    let known: { name: string; iconId: number | null | undefined } | undefined = names.get(r.tag);
    if (!known && lookups < WALL_LOOKUPS) {
      lookups++;
      const player = await getPlayer(r.tag).catch(() => null);
      if (player) known = { name: player.name, iconId: player.icon?.id };
    }
    if (!known) continue;
    entries.push({ tag: r.tag, name: known.name, icon: playerIconUrl(known.iconId ?? undefined), since: r.createdAt.toISOString() });
  }
  wall = { at: Date.now(), entries, count: rows.length };
  return wall;
}
