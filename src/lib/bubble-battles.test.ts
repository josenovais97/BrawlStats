import assert from 'node:assert/strict';
import { test } from 'node:test';

import { battleFromLog, battleFromStored, mergeBattles } from '@/lib/bubble-battles';
import { rankedExtras } from '@/lib/ranked-extras';
import type { BSBattleLogEntry, BSBattlePlayer } from '@/types/brawlstars';

const player = (tag: string, id: number, over: Partial<BSBattlePlayer> = {}): BSBattlePlayer => ({
  tag: `#${tag}`,
  name: tag.toLowerCase(),
  brawler: { id: 16_000_000 + id, name: `B${id}`, power: 11, trophies: 16 },
  bannedBrawler: { id: 16_000_000 + id + 50, name: 'X' },
  stats: { kills: id, deaths: 1, damageDealt: id * 1000, healing: 10, damageTaken: 900, modeStat: { type: 'goals', value: 1 } },
  ...over,
});

const entry = (over: Partial<BSBattleLogEntry['battle']> = {}): BSBattleLogEntry => ({
  battleTime: '20261210T095636.000Z',
  event: { id: 1, mode: 'brawlBall', map: 'Sneaky Fields' },
  battle: {
    mode: 'brawlBall',
    type: 'soloRanked',
    result: 'victory',
    duration: 100,
    starPlayer: player('PYL', 1),
    teams: [[player('PQR', 4), player('PYY', 5), player('PLL', 6)], [player('PCC', 3), player('PYL', 1), player('PGG', 2)]],
    ...over,
  },
});

test('a log game keeps both teams, the bans and the scoreboard, you first', () => {
  const g = battleFromLog(entry(), 'PYL', () => false)!;
  assert.equal(g.win, true);
  assert.equal(g.kind, 'R');
  assert.equal(g.vt, 'goals');
  assert.deepEqual(g.mine.map((p) => p.b - 16_000_000), [1, 3, 2]);
  assert.equal(g.mine[0].you, 1);
  assert.equal(g.mine[0].star, 1);
  assert.equal(g.mine[0].dm, 1000);
  assert.equal(g.mine[0].tk, 900);
  assert.deepEqual(g.bans, { mine: [16_000_051, 16_000_053, 16_000_052], foes: [16_000_054, 16_000_055, 16_000_056] });
});

test('an opted-out player is a brawler with no name or tag', () => {
  const g = battleFromLog(entry(), 'PYL', (t) => t === 'PYY')!;
  const hidden = g.foes.find((p) => p.b === 16_000_005)!;
  assert.equal('n' in hidden, false);
  assert.equal('t' in hidden, false);
  assert.equal(hidden.k, 5);
});

test('ladder games carry trophies, showdown its placement, friendlies nothing', () => {
  assert.equal(battleFromLog(entry({ type: 'ranked', trophyChange: -5 }), 'PYL', () => false)?.tr, -5);
  const solo = entry({ type: 'ranked', result: undefined, teams: undefined, rank: 3, players: [player('PYL', 1), player('PQR', 4)], trophyChange: 6 });
  const g = battleFromLog(solo, 'PYL', () => false)!;
  assert.deepEqual([g.place, g.win, g.mine.length, g.foes.length], [3, true, 1, 1]);
  assert.equal(battleFromLog(entry({ type: 'friendly' }), 'PYL', () => false), null);
});

test('a stored game reads back as the log showed it', () => {
  const x = rankedExtras(entry(), 'PYL');
  const row = { battleKey: '20261210T095636.000Z:PYL', brawlerId: 16_000_001, result: 'victory', mode: 'brawlBall', mapName: 'Sneaky Fields', allies: [16_000_003, 16_000_002], enemies: [16_000_004, 16_000_005, 16_000_006], bans: x.banIds, lineup: x.lineupStats, lobbyRank: 16 };
  const g = battleFromStored(row)!;
  const live = battleFromLog(entry(), 'PYL', () => false)!;
  assert.equal(g.t, live.t);
  assert.equal(g.s, 100);
  for (const side of ['mine', 'foes'] as const) {
    assert.deepEqual(g[side].map((p) => [p.b, p.k, p.d, p.dm, p.star]), live[side].map((p) => [p.b, p.k, p.d, p.dm, p.star]));
    assert.deepEqual(g.bans?.[side].toSorted(), live.bans?.[side].toSorted());
  }
  // Without the scoreboard it is still a game; with five bans the sides are unknown.
  assert.equal(battleFromStored({ ...row, lineup: [], bans: x.banIds.slice(1) })?.bans?.both?.length, 5);
});

test('the live copy of a game wins over the stored one', () => {
  const live = battleFromLog(entry(), 'PYL', () => false)!;
  const merged = mergeBattles([live], [{ ...live, mine: [] }, { ...live, t: '20261211T000000.000Z' }], 10);
  assert.deepEqual(merged.map((g) => [g.t.slice(6, 8), g.mine.length]), [['11', 3], ['10', 3]]);
});
