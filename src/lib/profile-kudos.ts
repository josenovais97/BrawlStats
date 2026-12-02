import 'server-only';

import { createHash } from 'node:crypto';

import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';
import { countsAsView } from '@/lib/profile-views';

/**
 * Kudos (2026-12-02, owner): visitors tap 🔥 👑 or 💪 on a Bubble Supporter's
 * profile; the totals show there and the Supporter sees the week's in the app.
 * Emoji only, so nothing to moderate. One kudos per visitor, profile and day
 * (a visitor is a hash of address and browser, kept in memory for the day
 * and never written), from browsers only. Counted in memory and written once
 * a minute, like profile views (lib/profile-views).
 */

export const KUDOS = ['fire', 'crown', 'muscle'] as const;
export type KudosKind = (typeof KUDOS)[number];
export type KudosTotals = Record<KudosKind, number>;

export function isKudosKind(value: unknown): value is KudosKind {
  return typeof value === 'string' && (KUDOS as readonly string[]).includes(value);
}

const FLUSH_MS = 60_000;
const SEEN_MAX = 100_000;
/** Kudos one address may give in a day, across every profile. */
const PER_ADDRESS = 60;

const pending = new Map<string, number>();
let seen = new Set<string>();
let perAddress = new Map<string, number>();
let seenDay = '';
let timer: ReturnType<typeof setTimeout> | null = null;

/** Notes a kudos. True when it counted. */
export function recordKudos(tag: string, kind: KudosKind, viewer: string, userAgent: string | null, now = new Date()): boolean {
  if (!countsAsView(userAgent) || isOptedOut(tag)) return false;
  const day = now.toISOString().slice(0, 10);
  if (day !== seenDay) {
    seen = new Set();
    perAddress = new Map();
    seenDay = day;
  }
  const given = perAddress.get(viewer) ?? 0;
  if (given >= PER_ADDRESS) return false;
  const key = createHash('sha256').update(`${viewer}\n${userAgent}\n${tag}`).digest('base64url').slice(0, 16);
  if (seen.has(key) || seen.size >= SEEN_MAX) return false;
  seen.add(key);
  perAddress.set(viewer, given + 1);
  const slot = `${day}|${kind}|${tag}`;
  pending.set(slot, (pending.get(slot) ?? 0) + 1);
  if (!timer) {
    timer = setTimeout(() => void flushKudos(), FLUSH_MS);
    timer.unref?.();
  }
  return true;
}

export async function flushKudos(): Promise<void> {
  if (timer) clearTimeout(timer);
  timer = null;
  if (pending.size === 0) return;
  const rows = [...pending].map(([slot, n]) => {
    const [day, kind, ...rest] = slot.split('|');
    return { day, kind, tag: rest.join('|'), n };
  });
  pending.clear();
  const prisma = getPrisma();
  if (!prisma) return;
  await prisma.$executeRaw`
    INSERT INTO profile_kudos (tag, day, kind, count)
    SELECT * FROM unnest(${rows.map((r) => r.tag)}::text[], ${rows.map((r) => r.day)}::date[], ${rows.map((r) => r.kind)}::text[], ${rows.map((r) => r.n)}::int[])
    ON CONFLICT (tag, day, kind) DO UPDATE SET count = profile_kudos.count + EXCLUDED.count
  `.catch(() => undefined);
}

function pendingFor(tag: string, since?: string): KudosTotals {
  const out: KudosTotals = { fire: 0, crown: 0, muscle: 0 };
  for (const [slot, n] of pending) {
    const [day, kind, ...rest] = slot.split('|');
    if (rest.join('|') !== tag || !isKudosKind(kind) || (since && day < since)) continue;
    out[kind] += n;
  }
  return out;
}

/** A profile's kudos over the last year, by kind, counting what is not written yet. */
export async function kudosTotals(tag: string): Promise<KudosTotals> {
  const out = pendingFor(tag);
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return out;
  const rows = await prisma.$queryRaw<{ kind: string; n: number }[]>`
    SELECT kind, SUM(count)::int AS n FROM profile_kudos
    WHERE tag = ${tag} AND day > current_date - 365
    GROUP BY kind
  `;
  for (const r of rows) if (isKudosKind(r.kind)) out[r.kind] += r.n;
  return out;
}

/** This week's (last seven days) and the year's kudos, all kinds together, for the app. */
export async function kudosSummary(tag: string, now = new Date()): Promise<{ week: number; total: number } | null> {
  const prisma = getPrisma();
  if (!prisma || isOptedOut(tag)) return null;
  const rows = await prisma.$queryRaw<{ week: number; total: number }[]>`
    SELECT COALESCE(SUM(count) FILTER (WHERE day > ${now}::date - 7), 0)::int AS week,
           COALESCE(SUM(count), 0)::int AS total
    FROM profile_kudos
    WHERE tag = ${tag} AND day > current_date - 365
  `;
  const sinceWeek = new Date(now.getTime() - 6 * 86_400_000).toISOString().slice(0, 10);
  const add = (t: KudosTotals) => t.fire + t.crown + t.muscle;
  return { week: (rows[0]?.week ?? 0) + add(pendingFor(tag, sinceWeek)), total: (rows[0]?.total ?? 0) + add(pendingFor(tag)) };
}
