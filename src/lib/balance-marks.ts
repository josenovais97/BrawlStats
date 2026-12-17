/**
 * Buff and nerf marks for the Bubble panel (2026-12-17, owner: "all ideas
 * seems nice, please build them").
 *
 * Which brawlers the latest balance changes touched, and which way: the
 * Brawl Stars Wiki's balance history on every brawler page (the same lines
 * the brawler pages and the app's patch-day alerts read), grouped into the
 * newest batch, plus what each one's adjusted Ranked win rate did since,
 * from the daily snapshots (getPatchSplit, as the patches page measures).
 *
 * The pure part is here; `getBalanceMarks` fetches.
 */
import type { BalanceChange } from '@/lib/brawler-wiki';

export type BalanceKind = 'buff' | 'nerf' | 'mixed' | 'change';

export interface BalanceMark {
  kind: BalanceKind;
  /** ISO date of this brawler's newest line in the batch. */
  date: string;
  /** Adjusted Ranked win rate after minus before, as a fraction; null until measurable. */
  delta: number | null;
}

/**
 * A batch older than this is not news: the marks go away rather than stay up
 * for a balance change everyone has long played with. Supercell changes
 * balance about once a month, so a batch normally gives way to the next one
 * well before this.
 */
export const BALANCE_FRESH_DAYS = 60;

/** Lines this close to the newest one belong to the same batch (a hotfix days after an update). */
export const BATCH_SPAN_DAYS = 7;

/** Days of snapshots after the change before its win-rate move is printed (as patch-impact). */
export const MIN_DAYS_AFTER = 3;

const DAY_MS = 86_400_000;

/**
 * Whether a line changes this one brawler. Bug fixes are not balance, and a
 * line about every brawler at once ("Every Brawler's movement speed was
 * increased") would mark the whole roster.
 */
export function countsAsBalance(change: BalanceChange): boolean {
  const text = change.text.trim();
  if (/^fix(ed)?\b/i.test(text)) return false;
  if (/\b(every|all) brawlers?('s)?\b/i.test(text)) return false;
  return true;
}

/**
 * The newest batch of balance changes across the roster, and each changed
 * brawler's direction: buffs only, nerfs only, both, or neither (a rework).
 * Empty when the newest batch is older than BALANCE_FRESH_DAYS.
 */
export function latestBatch(
  histories: { brawlerId: number; history: BalanceChange[] }[],
  now: Date,
): { date: string | null; marks: Map<number, Omit<BalanceMark, 'delta'>> } {
  const today = now.getTime();
  const at = (c: BalanceChange) => Date.parse(`${c.date}T00:00:00Z`);
  let newest = -Infinity;
  for (const { history } of histories) {
    for (const c of history) {
      const t = at(c);
      // Only a buff or a nerf starts a batch (2026-12-17): a new brawler's
      // "Hypercharge was added" weeks later hid the November balance changes.
      if (!Number.isFinite(t) || t > today || !countsAsBalance(c) || (c.kind !== 'Buff' && c.kind !== 'Nerf')) continue;
      if (t > newest) newest = t;
    }
  }
  const marks = new Map<number, Omit<BalanceMark, 'delta'>>();
  if (!Number.isFinite(newest) || today - newest > BALANCE_FRESH_DAYS * DAY_MS) return { date: null, marks };
  const from = newest - BATCH_SPAN_DAYS * DAY_MS;
  for (const { brawlerId, history } of histories) {
    let buffs = 0;
    let nerfs = 0;
    let other = 0;
    let last = '';
    for (const c of history) {
      const t = at(c);
      if (!Number.isFinite(t) || t < from || t > newest || !countsAsBalance(c)) continue;
      if (c.kind === 'Buff') buffs++;
      else if (c.kind === 'Nerf') nerfs++;
      else other++;
      if (c.date > last) last = c.date;
    }
    if (buffs + nerfs + other === 0) continue;
    const kind: BalanceKind = buffs && nerfs ? 'mixed' : buffs ? 'buff' : nerfs ? 'nerf' : 'change';
    marks.set(brawlerId, { kind, date: last });
  }
  return { date: new Date(newest).toISOString().slice(0, 10), marks };
}

/** The measured move, once there are enough days after the change to mean something. */
export function measuredDelta(
  split: { before: number | null; after: number | null; daysAfter: number } | undefined,
): number | null {
  if (!split || split.before === null || split.after === null || split.daysAfter < MIN_DAYS_AFTER) return null;
  return Math.round((split.after - split.before) * 1000) / 1000;
}
