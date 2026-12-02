import assert from 'node:assert/strict';
import { test } from 'node:test';

import { isKudosKind, recordKudos } from './profile-kudos';
import { alpha, isSupporterTheme, themeColors } from './supporter-theme';

const CHROME = 'Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36';

test('one kudos per visitor, profile and day', () => {
  const day = new Date('2026-12-02T10:00:00Z');
  assert.equal(recordKudos('#TESTKUDOS1', 'fire', '1.2.3.4', CHROME, day), true);
  assert.equal(recordKudos('#TESTKUDOS1', 'crown', '1.2.3.4', CHROME, day), false, 'a second kind the same day is not counted');
  assert.equal(recordKudos('#TESTKUDOS1', 'fire', '5.6.7.8', CHROME, day), true, 'someone else is');
  assert.equal(recordKudos('#TESTKUDOS2', 'muscle', '1.2.3.4', CHROME, day), true, 'another profile is');
  assert.equal(recordKudos('#TESTKUDOS1', 'fire', '1.2.3.4', CHROME, new Date('2026-12-03T10:00:00Z')), true, 'the next day is');
  assert.equal(recordKudos('#TESTKUDOS3', 'fire', '9.9.9.9', 'curl/8.5.0', day), false, 'not from a browser');
});

test('one address gives at most sixty a day', () => {
  const day = new Date('2026-12-05T10:00:00Z');
  let counted = 0;
  for (let i = 0; i < 80; i++) if (recordKudos(`#CAP${i}`, 'fire', '7.7.7.7', CHROME, day)) counted++;
  assert.equal(counted, 60);
});

test('kinds and themes are checked', () => {
  assert.equal(isKudosKind('crown'), true);
  assert.equal(isKudosKind('heart'), false);
  assert.equal(isSupporterTheme('galaxy'), true);
  assert.equal(isSupporterTheme('toString'), false);
  assert.equal(themeColors(null).a, '#ffc53d');
  assert.equal(alpha('#ffc53d', 0.5), 'rgba(255,197,61,0.5)');
});
