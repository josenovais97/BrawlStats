import assert from 'node:assert/strict';
import { test } from 'node:test';

import { countsAsBalance, latestBatch, measuredDelta } from '@/lib/balance-marks';

const line = (date: string, kind: 'Buff' | 'Nerf' | 'Neutral', text = 'Damage changed.') => ({ date, kind, text });

test('bug fixes and roster-wide lines are not balance', () => {
  assert.equal(countsAsBalance(line('2026-11-03', 'Neutral', 'Fixed a bug with Kit.')), false);
  assert.equal(countsAsBalance(line('2026-09-01', 'Neutral', "Every Brawler's movement speed was increased")), false);
  assert.equal(countsAsBalance(line('2026-11-03', 'Buff', "Shelly's Super damage was increased.")), true);
});

test('the newest batch, with hotfixes a few days later in it, and each direction', () => {
  const now = new Date('2026-12-17T12:00:00Z');
  const { date, marks } = latestBatch(
    [
      { brawlerId: 1, history: [line('2026-11-03', 'Buff'), line('2026-09-01', 'Nerf')] },
      { brawlerId: 2, history: [line('2026-11-07', 'Nerf')] },
      { brawlerId: 3, history: [line('2026-11-03', 'Buff'), line('2026-11-03', 'Nerf')] },
      { brawlerId: 4, history: [line('2026-11-03', 'Neutral', "Kit's Super duration was changed.")] },
      { brawlerId: 5, history: [line('2026-10-20', 'Buff')] },
      { brawlerId: 6, history: [line('2026-11-03', 'Neutral', 'Fixed a bug.')] },
    ],
    now,
  );
  assert.equal(date, '2026-11-07');
  assert.deepEqual(Object.fromEntries(marks), {
    1: { kind: 'buff', date: '2026-11-03' },
    2: { kind: 'nerf', date: '2026-11-07' },
    3: { kind: 'mixed', date: '2026-11-03' },
    4: { kind: 'change', date: '2026-11-03' },
  });
});

test('no marks once the newest batch is two months old, and none from the future', () => {
  assert.equal(latestBatch([{ brawlerId: 1, history: [line('2026-10-01', 'Buff')] }], new Date('2026-12-17T00:00:00Z')).marks.size, 0);
  const future = latestBatch([{ brawlerId: 1, history: [line('2026-12-20', 'Buff'), line('2026-12-10', 'Nerf')] }], new Date('2026-12-17T00:00:00Z'));
  assert.equal(future.date, '2026-12-10');
  assert.equal(future.marks.get(1)?.kind, 'nerf');
});

test('a win-rate move only after three days of snapshots', () => {
  assert.equal(measuredDelta({ before: 0.5, after: 0.524, daysAfter: 2 }), null);
  assert.equal(measuredDelta({ before: 0.5, after: 0.524, daysAfter: 14 }), 0.024);
  assert.equal(measuredDelta({ before: null, after: 0.5, daysAfter: 14 }), null);
  assert.equal(measuredDelta(undefined), null);
});

test('a later note with no buff or nerf does not start a batch', () => {
  const now = new Date('2026-12-17T12:00:00Z');
  const { date, marks } = latestBatch(
    [
      { brawlerId: 1, history: [line('2026-11-11', 'Nerf')] },
      { brawlerId: 112, history: [line('2026-12-12', 'Neutral', "Her Hypercharge was added.")] },
    ],
    now,
  );
  assert.equal(date, '2026-11-11');
  assert.deepEqual(Object.fromEntries(marks), { 1: { kind: 'nerf', date: '2026-11-11' } });
});
