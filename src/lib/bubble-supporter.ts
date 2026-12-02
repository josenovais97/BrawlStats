import 'server-only';

import { createHash } from 'node:crypto';

import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';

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

export function isSupporterToken(value: unknown): value is string {
  return typeof value === 'string' && TOKEN.test(value);
}

function hash(token: string): string {
  return createHash('sha256').update(token).digest('hex');
}

/** Puts the badge up (`on`) or takes it down. 'denied': down with a token that did not put it up. */
export async function setSupporter(tag: string, token: string, on: boolean): Promise<'ok' | 'bad' | 'denied'> {
  const prisma = getPrisma();
  if (!prisma || !isSupporterToken(token)) return 'bad';
  if (isOptedOut(tag)) return 'bad';
  const tokenHash = hash(token);
  if (on) {
    await prisma.bubbleSupporter.upsert({
      where: { tag },
      create: { tag, tokenHash },
      update: { tokenHash },
    });
    return 'ok';
  }
  const row = await prisma.bubbleSupporter.findUnique({ where: { tag } });
  if (!row) return 'ok';
  if (row.tokenHash !== tokenHash) return 'denied';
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

/**
 * When this tag's badge went up, or null for a tag without one. For the gold
 * profile (2026-12-02): the badge says "Supporter since Dec 2026". A badge
 * switched off and on again starts over, since switching off deletes the row.
 */
export async function supporterSince(tag: string): Promise<Date | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const row = await prisma.bubbleSupporter.findUnique({ where: { tag }, select: { createdAt: true } });
  return row?.createdAt ?? null;
}
