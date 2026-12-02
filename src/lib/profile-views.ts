import 'server-only';

import { createHash } from 'node:crypto';

import { disallowFor } from '@/lib/crawl-policy';
import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';

/**
 * Profile views (2026-12-02, owner): how often each brawlzone.net profile is
 * opened, for the Bubble app's "Profile views this week" (a Supporter perk).
 *
 * Counted in memory and written once a minute in one statement, so a profile
 * never waits on the database for it and a busy minute is still one write.
 * A restart loses at most that minute.
 *
 * One view per viewer, profile and day. A viewer is a hash of the address and
 * browser, held in memory for the day to tell repeats apart and never written
 * anywhere; profile_views keeps a count per tag and day and nothing else.
 * Search crawlers, link previews, Next's prefetches (the caller checks) and
 * anything that is not a browser do not count. The app's own Profile tab is
 * /player/<tag>/app, a different page, so a player reading their own profile
 * in the app does not count either.
 */

const FLUSH_MS = 60_000;
/** Distinct viewer-profile pairs remembered per day. Past this a flood stops counting rather than growing memory. */
const SEEN_MAX = 200_000;
const HEADLESS = /headless|lightpanda|phantomjs|puppeteer|playwright|selenium|electron/i;

const pending = new Map<string, number>();
let seen = new Set<string>();
let seenDay = '';
let timer: ReturnType<typeof setTimeout> | null = null;

/** A real browser that is not a crawler or link preview. */
export function countsAsView(userAgent: string | null | undefined): boolean {
  if (!userAgent || !userAgent.startsWith('Mozilla/')) return false;
  if (HEADLESS.test(userAgent)) return false;
  return disallowFor(userAgent) === null;
}

/** Notes a view of `tag` by `viewer` (an address). True when it counted. */
export function recordProfileView(tag: string, viewer: string, userAgent: string | null, now = new Date()): boolean {
  if (!countsAsView(userAgent) || isOptedOut(tag)) return false;
  const day = now.toISOString().slice(0, 10);
  if (day !== seenDay) {
    seen = new Set();
    seenDay = day;
  }
  const key = createHash('sha256').update(`${viewer}\n${userAgent}\n${tag}`).digest('base64url').slice(0, 16);
  if (seen.has(key) || seen.size >= SEEN_MAX) return false;
  seen.add(key);
  const slot = `${day}|${tag}`;
  pending.set(slot, (pending.get(slot) ?? 0) + 1);
  if (!timer) {
    timer = setTimeout(() => void flushProfileViews(), FLUSH_MS);
    timer.unref?.();
  }
  return true;
}

/** Writes the counts gathered so far. */
export async function flushProfileViews(): Promise<void> {
  if (timer) clearTimeout(timer);
  timer = null;
  if (pending.size === 0) return;
  const rows = [...pending];
  pending.clear();
  const prisma = getPrisma();
  if (!prisma) return;
  const days = rows.map(([slot]) => slot.slice(0, 10));
  const tags = rows.map(([slot]) => slot.slice(11));
  const views = rows.map(([, n]) => n);
  await prisma.$executeRaw`
    INSERT INTO profile_views (tag, day, views)
    SELECT * FROM unnest(${tags}::text[], ${days}::date[], ${views}::int[])
    ON CONFLICT (tag, day) DO UPDATE SET views = profile_views.views + EXCLUDED.views
  `.catch(() => undefined);
}

export interface ProfileViews {
  /** The last seven days, today included. */
  week: number;
  /** The seven days before those. */
  previous: number;
}

/** A profile's views this week and the week before, counting what is not written yet. */
export async function profileViews(tag: string, now = new Date()): Promise<ProfileViews | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const rows = await prisma.$queryRaw<{ week: number; previous: number }[]>`
    SELECT COALESCE(SUM(views) FILTER (WHERE day > ${now}::date - 7), 0)::int AS week,
           COALESCE(SUM(views) FILTER (WHERE day <= ${now}::date - 7), 0)::int AS previous
    FROM profile_views
    WHERE tag = ${tag} AND day > ${now}::date - 14
  `;
  const today = pending.get(`${now.toISOString().slice(0, 10)}|${tag}`) ?? 0;
  return { week: (rows[0]?.week ?? 0) + today, previous: rows[0]?.previous ?? 0 };
}
