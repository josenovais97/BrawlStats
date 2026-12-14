import { createHash, createHmac } from 'node:crypto';

import { followCount, type FollowColumns } from '@/lib/giveaway';

/**
 * The giveaway draw (see lib/giveaway): kept apart from the rules because it
 * needs Node's crypto, and the rules also run in the browser.
 */
export interface Ticket {
  code: string;
  playerTag: string;
  entries: number;
}

/**
 * The winner, from the beacon's randomness and the closed entry list.
 *
 * Tickets are sorted by code so the list's order cannot be chosen; the HMAC
 * of the list digest under the beacon value picks a point on the line of all
 * entries, so a ticket with 5 entries is 5 times as likely as one with 1.
 *
 * The digest covers what gets published, tags and points in that order
 * (2026-11-25), so anyone with the list can redo all of it: sha256 of the
 * "tag:points" lines, HMAC-SHA256 of that under the randomness, the first six
 * bytes modulo the number of tickets. Codes stay private: they are people's
 * entry pages.
 */
export function drawWinner(tickets: Ticket[], randomnessHex: string): { winner: Ticket; digest: string; point: number; total: number } {
  if (!tickets.length) throw new Error('no tickets');
  const sorted = [...tickets].sort((a, b) => a.code.localeCompare(b.code));
  const digest = createHash('sha256')
    .update(sorted.map((t) => `${t.playerTag}:${t.entries}`).join('\n'))
    .digest('hex');
  const total = sorted.reduce((s, t) => s + t.entries, 0);
  const mac = createHmac('sha256', Buffer.from(randomnessHex, 'hex')).update(digest).digest();
  // 48 bits is plenty for any realistic total and stays exact in a double.
  const point = mac.readUIntBE(0, 6) % total;
  let at = 0;
  for (const t of sorted) {
    at += t.entries;
    if (point < at) return { winner: t, digest, point, total };
  }
  throw new Error('unreachable');
}

/**
 * Several winners from one beacon (the skins giveaway, 2026-12-04: two a
 * draw). Each pick is `drawWinner` over the list without the winners before
 * it, so each has its own digest and point and anyone can redo them in turn.
 */
export function drawWinners(tickets: Ticket[], randomnessHex: string, count: number): ReturnType<typeof drawWinner>[] {
  const picks: ReturnType<typeof drawWinner>[] = [];
  let left = tickets;
  while (picks.length < count && left.length) {
    const pick = drawWinner(left, randomnessHex);
    picks.push(pick);
    left = left.filter((t) => t.code !== pick.winner.code);
  }
  return picks;
}

export interface EntryRow extends FollowColumns {
  code: string;
  playerTag: string;
  referredBy: string | null;
  discordUserId: string | null;
  dailyDays: number;
}

/**
 * The tickets for one draw, from the entries made before it. Players who
 * broke the rules (`removed`) are out and so are the friends' points they
 * brought; earlier winners (`won`) are out too, but the friends they brought
 * still count for whoever brought them.
 */
export function ticketsFor(rows: EntryRow[], removed: Set<string>, won: Set<string>, entries: (discord: boolean, referrals: number, follows: number, daily: number) => number): Ticket[] {
  const kept = rows.filter((r) => !removed.has(r.playerTag));
  const keptCodes = new Set(kept.map((r) => r.code));
  const referrals = new Map<string, number>();
  for (const r of kept) {
    if (r.referredBy && keptCodes.has(r.code)) referrals.set(r.referredBy, (referrals.get(r.referredBy) ?? 0) + 1);
  }
  return kept
    .filter((r) => !won.has(r.playerTag))
    .map((r) => ({
      code: r.code,
      playerTag: r.playerTag,
      entries: entries(Boolean(r.discordUserId), referrals.get(r.code) ?? 0, followCount(r), r.dailyDays),
    }));
}

/** A Bubble Supporter in the draw automatically: one ticket, as if they had entered, and no email. */
export interface SupporterEntry extends EntryRow {
  playerName: string;
  email: '';
  supporter: true;
}

/**
 * Bubble Supporters are in every draw (owner, 2026-12-14) with one ticket,
 * the same as entering by hand, never more: a paid chance would make the
 * draw a paid lottery. One who also entered keeps that entry instead, with
 * its points. Their code starts with "S-", which no real code does (codes are
 * eight letters and digits), so they sort into the line like anyone else.
 */
export function supporterEntries(supporters: readonly { tag: string; name: string }[], entered: ReadonlySet<string>): SupporterEntry[] {
  const seen = new Set<string>();
  return supporters
    .filter((s) => !entered.has(s.tag) && !seen.has(s.tag) && seen.add(s.tag))
    .map((s) => ({
      code: `S-${s.tag.replace(/^#/, '')}`,
      playerTag: s.tag,
      playerName: s.name,
      email: '',
      supporter: true,
      referredBy: null,
      discordUserId: null,
      dailyDays: 0,
      followedInstagram: false,
      followedTiktok: false,
      followedYoutube: false,
      followedTelegram: false,
      followedWhatsapp: false,
    }));
}
