import assert from 'node:assert/strict';
import { test } from 'node:test';

import type { BattleGame } from '@/lib/bubble-battles';
import { battleIso, scrubbed } from '@/lib/kept-games';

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
