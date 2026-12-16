import assert from 'node:assert/strict';
import { createHash, createHmac } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

import { DAILY_RUN, GIVEAWAY, PRIZES, PRIZE_COUNT, dailyRunAhead, doneWinning, drawsLeft, entriesFor, isCode, isOpen, newCode, nextDraw, normaliseEmail, prizeNames, prizesIn, prizesLeft, rank, skinsOf } from '@/lib/giveaway';
import { drawWinner, drawWinners, supporterEntries, ticketsFor } from '@/lib/giveaway-draw';
import { parseGiveawayDraws, parseGiveawayResult } from '@/lib/giveaway-result';

test('points: 1 to enter, +2 for Discord, +1 per friend with no cap', () => {
  assert.deepEqual(entriesFor(false, 0), { base: 1, discord: 0, follows: 0, referrals: 0, daily: 0, total: 1 });
  assert.equal(entriesFor(true, 3).total, 6);
  assert.equal(entriesFor(true, 50).total, 53);
  assert.equal(entriesFor(false, 0, 2).total, 3, '+1 per followed platform');
  assert.equal(entriesFor(false, 0, 9).follows, 5, 'never more than the five platforms');
  assert.equal(entriesFor(true, 1, 5, 12).total, 21, '+1 for each day of the daily challenge');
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
  const g = { id: 'x', opensAt: '2026-01-01T00:00:00Z', closesAt: '2026-02-01T00:00:00Z', draws: [{ at: '2026-02-01T00:00:00Z', prize: 'nita' as const, winners: 1 }] };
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

test('8 Nita and 13 Kit skins and 5 packs of Starr Drops, as many as there are vouchers; the next draw moves on as each one passes', () => {
  assert.deepEqual(prizesIn(GIVEAWAY.draws).map((p) => [p.name, p.count]), [['Whale Watch Nita', 8], ['Tabby Kit', 13], ['5 Super Rare Starr Drops', 5]]);
  assert.equal(PRIZE_COUNT, 26);
  assert.equal(GIVEAWAY.draws.at(-1)!.at, GIVEAWAY.closesAt);
  for (let i = 1; i < GIVEAWAY.draws.length; i++) assert.equal(Date.parse(GIVEAWAY.draws[i].at) > Date.parse(GIVEAWAY.draws[i - 1].at), true);
  assert.deepEqual(nextDraw(Date.parse('2026-12-05T00:00:00Z')), { at: '2026-12-10T20:00:00Z', prize: 'nita', winners: 2 });
  assert.deepEqual(nextDraw(Date.parse('2026-12-10T20:00:00Z')), { at: '2026-12-13T20:00:00Z', prize: 'kit', winners: 2 });
  assert.equal(nextDraw(Date.parse('2027-01-17T20:00:00Z')), null);
  for (const p of Object.values(PRIZES)) assert.equal(p.art.startsWith('/fankit/skin/'), p.skin);
});

test('every winner has 14 days to claim before that skin\'s vouchers stop working', () => {
  for (const d of GIVEAWAY.draws) assert.ok(Date.parse(d.at) + 14 * 86_400_000 < Date.parse(PRIZES[d.prize].validUntil), d.at);
});

test('the skins shown are the ones still to win, the next draw\'s first', () => {
  const names = (iso: string) => prizeNames(prizesLeft(Date.parse(iso)));
  assert.equal(names('2026-12-10T12:00:00Z'), 'Whale Watch Nita + Tabby Kit + 5 Super Rare Starr Drops');
  assert.equal(names('2026-12-11T12:00:00Z'), 'Tabby Kit + Whale Watch Nita + 5 Super Rare Starr Drops');
  assert.equal(names('2026-12-26T21:00:00Z'), 'Tabby Kit + Whale Watch Nita', 'the Starr Drops are gone');
  assert.equal(prizeNames(skinsOf(prizesLeft(Date.parse('2026-12-22T12:00:00Z')))), 'Whale Watch Nita + Tabby Kit');
  assert.equal(names('2027-01-02T12:00:00Z'), 'Tabby Kit');
  assert.equal(names('2027-02-01T12:00:00Z'), 'Whale Watch Nita + Tabby Kit + 5 Super Rare Starr Drops', 'all of them once it is over');
  assert.equal(drawsLeft(Date.parse('2027-01-11T00:00:00Z')).length, 1);
});

test('a draw every day of Christmas week, as the page says', () => {
  for (let at = Date.parse(DAILY_RUN.from); at <= Date.parse(DAILY_RUN.to); at += 86_400_000) {
    assert.equal(GIVEAWAY.draws.filter((d) => Date.parse(d.at) === at).length, 1, new Date(at).toISOString());
  }
  assert.equal(dailyRunAhead(Date.parse('2026-12-27T19:59:00Z')), true);
  assert.equal(dailyRunAhead(Date.parse(DAILY_RUN.to)), false);
});

test('one of each prize: a winner is done once they have won everything still to be drawn', () => {
  const drawn = [
    { draw: 1, winners: [{ tag: '#NITA' }, { tag: '#BOTH' }, { tag: null }] },
    { draw: 2, winners: [{ tag: '#KIT' }, { tag: '#BOTH' }] },
  ];
  assert.deepEqual([...doneWinning(drawn, Date.parse('2026-12-14T00:00:00Z'))], [], 'the Starr Drops are still to win');
  assert.deepEqual([...doneWinning(drawn, Date.parse('2026-12-27T00:00:00Z'))], ['#BOTH']);
  assert.deepEqual([...doneWinning(drawn, Date.parse('2027-01-01T00:00:00Z'))].sort(), ['#BOTH', '#KIT'], 'no Nita left to draw');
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
    code, playerTag, referredBy, discordUserId: null, followedInstagram: false, followedTiktok: false, followedYoutube: false, followedTelegram: false, followedWhatsapp: false, dailyDays: 0,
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
      { draw: 1, drawAt: '2026-12-10T20:00:00Z', round: 7, prize: 'Tabby Kit', winners: [{ name: 'Amy', tag: 'not a tag' }], video: 'https://brawlzone.net/social/viral/x/video.mp4' },
      { draw: 'x', drawAt: 'soon', winners: [] },
    ],
  };
  const d = parseGiveawayDraws(ok, 'gw2');
  assert.deepEqual(d.map((x) => x.draw), [1, 2]);
  assert.deepEqual(d[0].winners, [{ name: 'Amy', tag: null }]);
  assert.equal(d[0].video, 'https://brawlzone.net/social/viral/x/video.mp4');
  assert.deepEqual(d[1].winners, [{ name: 'Zed', tag: '#ZZZ9' }, { name: '', tag: null }]);
  assert.equal(d[0].prize, 'Tabby Kit');
  assert.equal(d[1].prize, null);
  assert.equal(d[1].video, null);
  assert.equal('list' in d[1], false, 'the entry list never reaches the page');
  assert.deepEqual(parseGiveawayDraws(ok, 'gw3'), []);
  assert.deepEqual(parseGiveawayDraws(null, 'gw2'), []);
});

test('the videos and Stories follow the same draws as the site', () => {
  const py = readFileSync('deploy/viral/make.py', 'utf8').split('GW_DRAWS = [')[1].split('\n]')[0];
  assert.deepEqual(
    [...py.matchAll(/\('([\d-]+)', '([^']+)', (\d+)\)/g)].map((m) => [m[1], m[2], Number(m[3])]),
    GIVEAWAY.draws.map((d) => [d.at.slice(0, 10), PRIZES[d.prize].name, d.winners]),
  );
  const sh = readFileSync('deploy/bin/brawlzone-ig-story', 'utf8').match(/GIVEAWAY_DRAWS="([^"]+)"/)![1];
  assert.deepEqual(sh.split(' '), GIVEAWAY.draws.map((d) => `${d.at.slice(0, 10)}:${d.prize}:${d.winners}`));
});

test('Bubble Supporters are in with one ticket, never more, and an entry of their own wins over it', () => {
  const total = (d: boolean, r: number, f: number, days: number) => entriesFor(d, r, f, days).total;
  const auto = supporterEntries(
    [
      { tag: '#AAA', name: 'Entered too' },
      { tag: '#SUP', name: 'Supporter' },
      { tag: '#SUP', name: 'Twice' },
    ],
    new Set(['#AAA']),
  );
  assert.deepEqual(auto.map((a) => [a.code, a.playerTag, a.playerName, a.email, a.supporter]), [['S-SUP', '#SUP', 'Supporter', '', true]]);
  assert.equal(isCode(auto[0].code), false, 'no real entry code can look like a Supporter one');
  const tickets = ticketsFor([...auto], new Set(), new Set(), total);
  assert.deepEqual(tickets.map((t) => t.entries), [1]);
  // A winner of that skin leaves later draws like anyone else.
  assert.equal(ticketsFor([...auto], new Set(), new Set(['#SUP']), total).length, 0);
});
