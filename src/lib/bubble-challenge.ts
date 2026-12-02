import 'server-only';

import { randomBytes } from 'node:crypto';

import { getPlayer } from '@/lib/bs-api';
import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';

/**
 * Friend challenges in the Bubble app (2026-12-02, owner): "first to 10
 * Ranked wins today" against one friend. The server only keeps who, the
 * target and the window; both apps count the wins from the games they
 * already follow (Tally) and post the result in the squad feed.
 *
 * Anyone can name any tag, as with feed reactions, so: names come from the
 * game, not from the caller; five challenges a day per challenger; one open
 * challenge per pair; the challenged app shows a stranger's challenge
 * without a notification.
 */

export const CHALLENGE_TARGETS = [3, 5, 10] as const;
export const CHALLENGE_HOURS = 24;
const PER_DAY = 5;

export interface ChallengeRow {
  id: string;
  from: string;
  to: string;
  fromName: string;
  toName: string;
  target: number;
  startsAt: string;
  endsAt: string;
  declined: boolean;
}

export function isChallengeTarget(value: unknown): value is (typeof CHALLENGE_TARGETS)[number] {
  return typeof value === 'number' && (CHALLENGE_TARGETS as readonly number[]).includes(value);
}

type Row = {
  id: string;
  fromTag: string;
  toTag: string;
  fromName: string;
  toName: string;
  target: number;
  startsAt: Date;
  endsAt: Date;
  declined: boolean;
};

function out(r: Row): ChallengeRow {
  return {
    id: r.id,
    from: r.fromTag,
    to: r.toTag,
    fromName: r.fromName,
    toName: r.toName,
    target: r.target,
    startsAt: r.startsAt.toISOString(),
    endsAt: r.endsAt.toISOString(),
    declined: r.declined,
  };
}

async function nameOf(tag: string): Promise<string | null> {
  const prisma = getPrisma();
  const known = await prisma?.playerName.findUnique({ where: { tag }, select: { name: true } }).catch(() => null);
  if (known?.name) return known.name;
  return (await getPlayer(tag).catch(() => null))?.name ?? null;
}

export async function createChallenge(
  from: string,
  to: string,
  target: number,
  now = new Date(),
): Promise<{ result: 'ok' | 'open'; challenge: ChallengeRow } | { result: 'bad' | 'busy' }> {
  const prisma = getPrisma();
  if (!prisma || from === to || isOptedOut(from) || isOptedOut(to)) return { result: 'bad' };
  const open = await prisma.bubbleChallenge.findFirst({
    where: {
      endsAt: { gt: now },
      declined: false,
      OR: [
        { fromTag: from, toTag: to },
        { fromTag: to, toTag: from },
      ],
    },
  });
  if (open) return { result: 'open', challenge: out(open) };
  const today = await prisma.bubbleChallenge.count({
    where: { fromTag: from, startsAt: { gt: new Date(now.getTime() - 24 * 3_600_000) } },
  });
  if (today >= PER_DAY) return { result: 'busy' };
  const [fromName, toName] = await Promise.all([nameOf(from), nameOf(to)]);
  if (!fromName || !toName) return { result: 'bad' };
  const row = await prisma.bubbleChallenge.create({
    data: {
      id: randomBytes(9).toString('base64url'),
      fromTag: from,
      toTag: to,
      fromName,
      toName,
      target,
      startsAt: now,
      endsAt: new Date(now.getTime() + CHALLENGE_HOURS * 3_600_000),
    },
  });
  return { result: 'ok', challenge: out(row) };
}

/** A tag's challenges, sent and received, from the last three days. */
export async function challengesFor(tag: string, now = new Date()): Promise<ChallengeRow[]> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return [];
  const rows = await prisma.bubbleChallenge.findMany({
    where: { OR: [{ fromTag: tag }, { toTag: tag }], endsAt: { gt: new Date(now.getTime() - 3 * 86_400_000) } },
    orderBy: { startsAt: 'desc' },
    take: 20,
  });
  return rows.map(out);
}

/** The challenged player says no. True when it was theirs to decline. */
export async function declineChallenge(id: string, tag: string): Promise<boolean> {
  const prisma = getPrisma();
  if (!prisma) return false;
  const { count } = await prisma.bubbleChallenge.updateMany({ where: { id, toTag: tag }, data: { declined: true } });
  return count > 0;
}
