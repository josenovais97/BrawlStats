import assert from 'node:assert/strict';
import { test } from 'node:test';

import type { BattleGame } from '@/lib/bubble-battles';
import { battleIso, onePerTime, scrubbed, seenFrom } from '@/lib/kept-games';

test('a battle log time reads as an ISO time', () => {
  assert.equal(battleIso('20261210T095636.000Z'), '2026-12-10T09:56:36.000Z');
  assert.equal(battleIso('20261210T095636Z'), '2026-12-10T09:56:36.000Z');
  assert.equal(battleIso('2026-12-10'), null);
  assert.equal(battleIso(''), null);
});

test('a player who opted out after the game loses their name in the archive, nobody else does', () => {
  const game: BattleGame = {
    t: '20261210T095636.000Z',
    kind: 'R',
    win: true,
    m: 'knockout',
    mk: "Belle's Rock",
    s: 120,
    mine: [{ b: 16000000, n: 'Me', t: '#ME', you: 1 }],
    foes: [
      { b: 16000001, n: 'Gone', t: '#GONE' },
      { b: 16000002, n: 'Stays', t: '#STAYS' },
    ],
  };
  const out = scrubbed(game, (tag) => tag === '#GONE');
  assert.deepEqual(out.foes[0], { b: 16000001 });
  assert.deepEqual(out.foes[1], { b: 16000002, n: 'Stays', t: '#STAYS' });
  assert.deepEqual(out.mine, game.mine);
  assert.equal(game.foes[0].n, 'Gone', 'the stored copy is not changed');
});

test("a kept game reads from a friend's side: their brawler, their numbers, their result", () => {
  const game: BattleGame = {
    t: '20261229T141607.000Z',
    kind: 'R',
    win: false,
    m: 'knockout',
    mk: 'New Horizons',
    s: 112,
    mine: [
      { b: 16000048, n: 'Me', t: 'ME', k: 0, d: 2, dm: 15239, h: 6196, you: 1 },
      { b: 16000103, n: 'Friend', t: 'FRIEND', k: 3, d: 1, dm: 16586, h: 1768, star: 1 },
      { b: 16000079 },
    ],
    foes: [
      { b: 16000031, n: 'Rival', t: 'RIVAL', k: 4, d: 0, dm: 27145, h: 17106 },
      { b: 16000075, t: 'NONUMBERS' },
      { b: 16000099 },
    ],
  };
  const time = Date.parse('2026-12-29T14:16:07.000Z');
  assert.deepEqual(seenFrom(game, 'FRIEND'), {
    time,
    brawlerId: 16000103,
    win: false,
    mode: 'knockout',
    map: 'New Horizons',
    allies: [16000048, 16000079],
    enemies: [16000031, 16000075, 16000099],
    combat: { kills: 3, deaths: 1, damage: 16586, healing: 1768, seconds: 112, star: true },
  });
  const rival = seenFrom(game, 'RIVAL');
  assert.equal(rival?.win, true, 'the other side won what we lost');
  assert.deepEqual(rival?.allies, [16000075, 16000099]);
  assert.equal(rival?.combat?.star, false);
  assert.equal(seenFrom(game, 'NONUMBERS')?.combat, null, 'a game without their numbers still counts as a game');
  assert.equal(seenFrom(game, 'STRANGER'), null);
  assert.equal(seenFrom({ ...game, win: null }, 'FRIEND'), null, 'a draw is not decided');
  assert.equal(seenFrom({ ...game, kind: 'T' }, 'FRIEND'), null, 'trophy games do not count');
  assert.equal(seenFrom({ ...game, s: null }, 'FRIEND')?.combat, null, 'no length, no damage a second');
});

test('two games at one time are kept as one, the one with the names', () => {
  const at = (t: string, n?: string) => ({ t, mine: [{ b: 1, ...(n ? { n } : {}) }], foes: [] }) as unknown as BattleGame;
  const a = '20261230T180000.000Z';
  const b = '20261230T181000.000Z';
  const kept = onePerTime([at(a), at(b, 'X'), at(a, 'Y'), at(b)]);
  assert.deepEqual(kept.map((g) => [g.t, g.mine[0].n]), [[a, 'Y'], [b, 'X']]);
});
