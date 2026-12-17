/**
 * The upgrade planner (Bubble panel, Builds tab, 2026-12-17): where the next
 * coins go for Ranked this season.
 *
 * Plain rules, so every line can say why it is there:
 * - Only brawlers you own, among the strongest at your rank (S and A in that
 *   rank's tier list; B too when S and A have fewer than six).
 * - For each, what Ranked asks for that is missing: power 11, a gadget, a
 *   star power, two gears, and the hypercharge only where its owners
 *   measurably win more on that brawler (lib/upgrade-worth).
 * - Strongest tier first; inside a tier, the cheapest to finish first.
 */
import { coinsBetweenLevels, MAX_POWER_LEVEL, powerPointsBetweenLevels, UNLOCK_COINS } from '@/lib/progression';
import type { OwnedBrawler } from '@/lib/bubble-account';
import type { Tier } from '@/types/stats';

export type PlanStepKind = 'power' | 'gadget' | 'starPower' | 'gears' | 'hyperCharge';

export interface PlanStep {
  kind: PlanStepKind;
  coins: number;
  powerPoints: number;
  /** power: the level now. gears: how many to buy. hyperCharge: the measured gap (0.031 = +3.1 points). */
  value?: number;
}

export interface PlanItem {
  brawlerId: number;
  tier: Tier;
  steps: PlanStep[];
  coins: number;
  powerPoints: number;
}

export interface Plan {
  items: PlanItem[];
  coins: number;
  powerPoints: number;
}

export interface PlanEntry {
  brawlerId: number;
  tier: Tier;
  metaScore: number | null;
}

export interface PlanWorth {
  brawlerId: number;
  kind: string;
  delta: number;
}

const TIER_ORDER: Tier[] = ['S', 'A', 'B', 'C', 'D', 'E', 'F'];
/** A hypercharge is planned only when owners win at least this much more (1 point). */
export const HC_MIN_GAIN = 0.01;
const GEARS_WANTED = 2;

/** What one owned brawler still needs for Ranked; empty when it has it all. */
export function stepsFor(owned: OwnedBrawler, hcGain: number | null): PlanStep[] {
  const steps: PlanStep[] = [];
  if (owned.power < MAX_POWER_LEVEL) {
    steps.push({
      kind: 'power',
      coins: coinsBetweenLevels(owned.power, MAX_POWER_LEVEL),
      powerPoints: powerPointsBetweenLevels(owned.power, MAX_POWER_LEVEL),
      value: owned.power,
    });
  }
  // Items are only known on rosters fetched since 2026-12-17; unknown is not "missing".
  if (owned.gadgets && owned.gadgets.length === 0) steps.push({ kind: 'gadget', coins: UNLOCK_COINS.gadget, powerPoints: 0 });
  if (owned.starPowers && owned.starPowers.length === 0) steps.push({ kind: 'starPower', coins: UNLOCK_COINS.starPower, powerPoints: 0 });
  if (owned.gears && owned.gears.length < GEARS_WANTED) {
    const n = GEARS_WANTED - owned.gears.length;
    steps.push({ kind: 'gears', coins: n * UNLOCK_COINS.gear, powerPoints: 0, value: n });
  }
  if (!owned.hypercharge && hcGain !== null && hcGain >= HC_MIN_GAIN) {
    steps.push({ kind: 'hyperCharge', coins: UNLOCK_COINS.hyperCharge, powerPoints: 0, value: hcGain });
  }
  return steps;
}

export function buildPlan(entries: PlanEntry[], owned: Map<number, OwnedBrawler>, worth: PlanWorth[]): Plan {
  const hc = new Map(worth.filter((w) => w.kind === 'hyperCharge').map((w) => [w.brawlerId, w.delta]));
  const top = entries.filter((e) => e.tier === 'S' || e.tier === 'A');
  const pool = top.length >= 6 ? top : entries.filter((e) => e.tier === 'S' || e.tier === 'A' || e.tier === 'B');

  const items: PlanItem[] = [];
  for (const e of pool) {
    const o = owned.get(e.brawlerId);
    if (!o) continue;
    const steps = stepsFor(o, hc.get(e.brawlerId) ?? null);
    if (steps.length === 0) continue;
    items.push({
      brawlerId: e.brawlerId,
      tier: e.tier,
      steps,
      coins: steps.reduce((a, s) => a + s.coins, 0),
      powerPoints: steps.reduce((a, s) => a + s.powerPoints, 0),
    });
  }
  const score = new Map(entries.map((e) => [e.brawlerId, e.metaScore ?? 0]));
  items.sort(
    (a, b) =>
      TIER_ORDER.indexOf(a.tier) - TIER_ORDER.indexOf(b.tier) ||
      a.coins - b.coins ||
      (score.get(b.brawlerId) ?? 0) - (score.get(a.brawlerId) ?? 0),
  );
  return {
    items,
    coins: items.reduce((a, i) => a + i.coins, 0),
    powerPoints: items.reduce((a, i) => a + i.powerPoints, 0),
  };
}
