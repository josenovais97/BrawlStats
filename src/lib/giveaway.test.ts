import assert from 'node:assert/strict';
import { createHash, createHmac } from 'node:crypto';
import { test } from 'node:test';

import { GIVEAWAY, PRIZE_ART, PRIZE_COUNT, entriesFor, isCode, isOpen, newCode, nextDraw, normaliseEmail, rank } from '@/lib/giveaway';
import { drawWinner, drawWinners, ticketsFor } from '@/lib/giveaway-draw';
import { parseGiveawayDraws, parseGiveawayResult } from '@/lib/giveaway-result';

test('points: 1 to enter, +2 for Discord, +1 per friend with no cap', () => {
  assert.deepEqual(entriesFor(false, 0), { base: 1, discord: 0, follows: 0, referrals: 0, total: 1 });
  assert.equal(entriesFor(true, 3).total, 6);
  assert.equal(entriesFor(true, 50).total, 53);
  assert.equal(entriesFor(false, 0, 2).total, 3, '+1 per followed platform');
  assert.equal(entriesFor(false, 0, 9).follows, 3, 'never more than the three platforms');
});

test('codes are eight readable characters', () => {
  let i = 0;
  const code = newCode(() => i++ % 5);
  assert.equal(code.length, 8);
  assert.ok(isCode(code));
  assert.equal(isCode('ABCD0OIL'), false);
  assert.equal(isCode('short'), false);
});

test('emails are trimmed, lowercased and sanity-checked', () => {
  assert.equal(normaliseEmail('  Kid@Example.COM '), 'kid@example.com');
  assert.equal(normaliseEmail('nope'), null);
  assert.equal(normaliseEmail('a@b'), null);
});

test('open between the dates only', () => {
  const g = { id: 'x', prize: '', opensAt: '2026-01-01T00:00:00Z', closesAt: '2026-02-01T00:00:00Z', draws: ['2026-02-01T00:00:00Z'], winnersPerDraw: 1 };
  assert.equal(isOpen(Date.parse('2025-12-31T23:59:59Z'), g), false);
  assert.equal(isOpen(Date.parse('2026-01-15T00:00:00Z'), g), true);
  assert.equal(isOpen(Date.parse('2026-02-01T00:00:00Z'), g), false);
});

test('most points wins; a tie goes to whoever entered first', () => {
  const rows = [
    { code: 'A', playerName: 'late tie', points: 9, enteredAt: 20 },
    { code: 'B', playerName: 'low', points: 3, enteredAt: 1 },
    { code: 'C', playerName: 'early tie', points: 9, enteredAt: 10 },
  ];
  assert.deepEqual(rank(rows).map((r) => r.playerName), ['early tie', 'late tie', 'low']);
});

test('the draw is deterministic, order-proof and weighted by points', () => {
  const tickets = [
    { code: 'AAAAAAAA', playerTag: '#A', entries: 1 },
    { code: 'BBBBBBBB', playerTag: '#B', entries: 9 },
  ];
  const r = 'ab'.repeat(32);
  const one = drawWinner(tickets, r);
  assert.deepEqual(drawWinner([...tickets].reverse(), r), one, 'input order does not matter');
  let b = 0;
  for (let i = 0; i < 2000; i++) {
    if (drawWinner(tickets, i.toString(16).padStart(64, '0')).winner.code === 'BBBBBBBB') b++;
  }
  assert.ok(b > 1700 && b < 1900, String(b));
});

test('the published list is enough to redo the draw', () => {
  const tickets = [
    { code: 'CCCCCCCC', playerTag: '#C', entries: 4 },
    { code: 'AAAAAAAA', playerTag: '#A', entries: 1 },
    { code: 'BBBBBBBB', playerTag: '#B', entries: 9 },
  ];
  const r = '3c'.repeat(32);
  const drawn = drawWinner(tickets, r);
  // What a reader has: tags and points, in the order of the draw.
  const list = [['#A', 1], ['#B', 9], ['#C', 4]] as const;
  const digest = createHash('sha256').update(list.map(([t, n]) => `${t}:${n}`).join('\n')).digest('hex');
  const point = createHmac('sha256', Buffer.from(r, 'hex')).update(digest).digest().readUIntBE(0, 6) % 14;
  let at = 0;
  const winner = list.find(([, n]) => (at += n) > point)![0];
  assert.deepEqual({ digest, point, winner }, { digest: drawn.digest, point: drawn.point, winner: drawn.winner.playerTag });
});

test('a result only shows when the list, the ticket and the winner agree', () => {
  const good = {
    giveaway: 'gw1', winner: { name: 'Someone', tag: '#B' }, ticket: 3, tickets: 14, round: 7, randomness: 'ab'.repeat(32), digest: 'cd'.repeat(32),
    video: 'https://www.youtube.com/shorts/abc', list: [['#A', 1], ['#B', 9], ['#C', 4]],
  };
  const ok = parseGiveawayResult(good, 'gw1')!;
  assert.equal(ok.entrants, 3);
  assert.equal(ok.winnerRow, 1);
  assert.deepEqual(ok.list[1], { tag: '#B', points: 9, from: 2, to: 10 });
  assert.equal(parseGiveawayResult({ ...good, winner: { name: 'Someone', tag: null } }, 'gw1')!.winner.tag, null, 'a winner may keep the tag off the page');
  assert.equal(parseGiveawayResult({ ...good, video: 'javascript:alert(1)' }, 'gw1')!.video, null);
  assert.equal(parseGiveawayResult({ ...good, tickets: 15 }, 'gw1'), null, 'the list must add up');
  assert.equal(parseGiveawayResult({ ...good, ticket: 15 }, 'gw1'), null);
  assert.equal(parseGiveawayResult({ ...good, ticket: 11 }, 'gw1'), null, 'the ticket is not that winner\'s');
  assert.equal(parseGiveawayResult({ ...good, giveaway: 'gw0' }, 'gw1'), null);
  assert.equal(parseGiveawayResult(good), null);
  assert.equal(parseGiveawayResult(null), null);
});

test('eight skins, two a week; the next draw moves on as each one passes', () => {
  assert.equal(PRIZE_COUNT, 8);
  assert.equal(GIVEAWAY.draws.at(-1), GIVEAWAY.closesAt);
  for (let i = 1; i < GIVEAWAY.draws.length; i++) assert.equal(Date.parse(GIVEAWAY.draws[i]) > Date.parse(GIVEAWAY.draws[i - 1]), true);
  assert.equal(nextDraw(Date.parse('2026-12-05T00:00:00Z')), '2026-12-10T20:00:00Z');
  assert.equal(nextDraw(Date.parse('2026-12-10T20:00:00Z')), '2026-12-17T20:00:00Z');
  assert.equal(nextDraw(Date.parse('2026-12-31T20:00:00Z')), null);
  assert.equal(PRIZE_ART.startsWith('/fankit/skin/'), true);
});

test('two winners a draw: the second is drawn over the list without the first', () => {
  const tickets = [
    { code: 'A', playerTag: '#AAA', entries: 3 },
    { code: 'B', playerTag: '#BBB', entries: 1 },
    { code: 'C', playerTag: '#CCC', entries: 5 },
  ];
  const r = 'ab'.repeat(32);
  const picks = drawWinners(tickets, r, 2);
  assert.equal(picks.length, 2);
  assert.notEqual(picks[0].winner.code, picks[1].winner.code);
  assert.deepEqual(picks[0], drawWinner(tickets, r));
  assert.deepEqual(picks[1], drawWinner(tickets.filter((t) => t.code !== picks[0].winner.code), r));
  // Fewer players than prizes: everyone wins, nobody twice.
  assert.equal(drawWinners(tickets.slice(0, 1), r, 2).length, 1);
});

test('earlier winners leave the draw, but the friends they brought still count', () => {
  const row = (code: string, playerTag: string, referredBy: string | null = null) => ({
    code, playerTag, referredBy, discordUserId: null, followedInstagram: false, followedTiktok: false, followedYoutube: false,
  });
  const rows = [row('A', '#AAA'), row('B', '#BBB', 'A'), row('C', '#CCC', 'B'), row('D', '#DDD', 'A')];
  const total = (d: boolean, r: number, f: number) => entriesFor(d, r, f).total;
  // B won last week: out, but A keeps the point for bringing B.
  const t1 = ticketsFor(rows, new Set(), new Set(['#BBB']), total);
  assert.deepEqual(t1.map((t) => [t.code, t.entries]), [['A', 3], ['C', 1], ['D', 1]]);
  // D broke the rules: out, and so is the point D brought A.
  const t2 = ticketsFor(rows, new Set(['#DDD']), new Set(), total);
  assert.deepEqual(t2.map((t) => [t.code, t.entries]), [['A', 2], ['B', 2], ['C', 1]]);
});

test('the winners file: bad rows are dropped, colour codes and odd tags never reach the page', () => {
  const ok = {
    giveaway: 'gw2',
    draws: [
      { draw: 2, drawAt: '2026-12-17T20:00:00Z', round: 9, winners: [{ name: '<c3>Zed</c>', tag: '#ZZZ9' }, { name: '', tag: null }], list: [['#ZZZ9', 1], ['hidden', 2]], video: 'javascript:alert(1)' },
      { draw: 1, drawAt: '2026-12-10T20:00:00Z', round: 7, winners: [{ name: 'Amy', tag: 'not a tag' }], list: [['#AAA', 1]], video: 'https://brawlzone.net/social/viral/x/video.mp4' },
      { draw: 'x', drawAt: 'soon', winners: [] },
    ],
  };
  const d = parseGiveawayDraws(ok, 'gw2');
  assert.deepEqual(d.map((x) => x.draw), [1, 2]);
  assert.deepEqual(d[0].winners, [{ name: 'Amy', tag: null }]);
  assert.equal(d[0].video, 'https://brawlzone.net/social/viral/x/video.mp4');
  assert.deepEqual(d[1].winners, [{ name: 'Zed', tag: '#ZZZ9' }, { name: '', tag: null }]);
  assert.equal(d[1].video, null);
  assert.equal(d[1].entrants, 2);
  assert.deepEqual(parseGiveawayDraws(ok, 'gw3'), []);
  assert.deepEqual(parseGiveawayDraws(null, 'gw2'), []);
});
