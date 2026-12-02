import 'server-only';

import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';

/**
 * Daily challenge results from the Bubble app (2026-12-02, owner: "daily
 * Brawldle in the app, with friends' scores in Feed"). The app plays the
 * site's /daily-challenge and sends each finished puzzle with the player's
 * tag; friends' apps read them for the squad feed. Kept two weeks.
 */

export const DAILY_MODES = ['classic', 'shadow', 'zoom'] as const;
export type DailyMode = (typeof DAILY_MODES)[number];
export type DailyResults = Record<string, Partial<Record<DailyMode, { s: boolean; g: number }>>>;

export function isDailyMode(value: unknown): value is DailyMode {
  return typeof value === 'string' && (DAILY_MODES as readonly string[]).includes(value);
}

/** Today or yesterday (UTC), the only days a result may be for. */
export function isRecentDay(day: unknown, now = new Date()): day is string {
  if (typeof day !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(day)) return false;
  const today = now.toISOString().slice(0, 10);
  const yesterday = new Date(now.getTime() - 86_400_000).toISOString().slice(0, 10);
  return day === today || day === yesterday;
}

export async function recordDaily(tag: string, day: string, mode: DailyMode, solved: boolean, guesses: number): Promise<boolean> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return false;
  const when = new Date(`${day}T00:00:00Z`);
  await prisma.bubbleDaily.upsert({
    where: { tag_day_mode: { tag, day: when, mode } },
    create: { tag, day: when, mode, solved, guesses },
    update: {},
  });
  return true;
}

export async function dailyResults(tags: readonly string[], day: string): Promise<DailyResults> {
  const prisma = getPrisma();
  const wanted = tags.filter((t) => !isOptedOut(t));
  if (!prisma || wanted.length === 0) return {};
  const rows = await prisma.bubbleDaily.findMany({
    where: { tag: { in: wanted }, day: new Date(`${day}T00:00:00Z`) },
    select: { tag: true, mode: true, solved: true, guesses: true },
  });
  const out: DailyResults = {};
  for (const r of rows) if (isDailyMode(r.mode)) (out[r.tag] ??= {})[r.mode] = { s: r.solved, g: r.guesses };
  return out;
}
