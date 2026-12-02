import assert from 'node:assert/strict';
import { test } from 'node:test';

import { bestOnMap } from '@/components/bubble/panel-mine';

import { isChallengeTarget } from './bubble-challenge';
import { isDailyMode, isRecentDay } from './bubble-daily';

test('a daily result is for today or yesterday, UTC', () => {
  const now = new Date('2026-12-02T00:30:00Z');
  assert.equal(isRecentDay('2026-12-02', now), true);
  assert.equal(isRecentDay('2026-12-01', now), true);
  assert.equal(isRecentDay('2026-11-30', now), false);
  assert.equal(isRecentDay('2026-12-03', now), false);
  assert.equal(isRecentDay('yesterday', now), false);
  assert.equal(isDailyMode('zoom'), true);
  assert.equal(isDailyMode('hard'), false);
});

test('challenge targets are 3, 5 or 10 wins', () => {
  assert.equal(isChallengeTarget(5), true);
  assert.equal(isChallengeTarget(4), false);
  assert.equal(isChallengeTarget('5'), false);
});

test('the best brawler on a map needs two wins and leads on wins minus losses', () => {
  assert.deepEqual(bestOnMap({ w: 9, l: 4, b: { '1': [5, 1], '2': [3, 0], '3': [1, 0] } }), { id: 1, w: 5, l: 1 });
  assert.equal(bestOnMap({ w: 1, l: 3, b: { '1': [1, 3] } }), null);
});
