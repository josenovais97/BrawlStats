import assert from 'node:assert/strict';
import { test } from 'node:test';

import { battleTimeMs, eloChange, overlayTheme, record, updateTally, type OverlayData } from '@/lib/stream-overlay';

const data = (elo: number | null, games: { t: string; win: boolean }[] = []): OverlayData => ({
  name: 'x',
  elo,
  rank: null,
  rankIcon: null,
  next: null,
  nextIcon: null,
  share: null,
  supporter: false,
  games,
});
const START = Date.UTC(2026, 11, 17, 13, 0, 0);

test('battle times parse', () => {
  assert.equal(battleTimeMs('20261217T130000.000Z'), START);
  assert.equal(battleTimeMs('nope'), null);
});

test('only games after the start count, and the log is merged across readings', () => {
  let t = updateTally(null, 'AAA', data(5000, [{ t: '20261217T125900.000Z', win: true }]), START);
  assert.deepEqual(record(t), { wins: 0, losses: 0 });
  t = updateTally(t, 'AAA', data(5030, [{ t: '20261217T130500.000Z', win: true }, { t: '20261217T125900.000Z', win: true }]), START + 600_000);
  t = updateTally(t, 'AAA', data(5010, [{ t: '20261217T131000.000Z', win: false }, { t: '20261217T130500.000Z', win: true }]), START + 900_000);
  assert.deepEqual(record(t), { wins: 1, losses: 1 });
  assert.equal(eloChange(t, 5010), 10);
});

test('another tag, or twelve hours on, is a new stream', () => {
  const t = updateTally(null, 'AAA', data(5000), START);
  assert.equal(updateTally(t, 'BBB', data(7000), START + 1000).startElo, 7000);
  const later = updateTally(t, 'AAA', data(5200), START + 13 * 3600_000);
  assert.equal(later.startElo, 5200);
  assert.equal(eloChange(later, 5200), 0);
});

test('Supporter themes only for Supporters; unknown is navy', () => {
  assert.equal(overlayTheme('ruby', false), 'navy');
  assert.equal(overlayTheme('ruby', true), 'ruby');
  assert.equal(overlayTheme('clear', false), 'clear');
  assert.equal(overlayTheme('<x>', true), 'navy');
  assert.equal(overlayTheme(null, true), 'navy');
});
