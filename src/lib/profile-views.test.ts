import assert from 'node:assert/strict';
import { test } from 'node:test';

import { countsAsView, recordProfileView } from './profile-views';

const CHROME = 'Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36';

test('only real browsers count as a profile view', () => {
  assert.equal(countsAsView(CHROME), true);
  assert.equal(countsAsView(null), false);
  assert.equal(countsAsView('curl/8.5.0'), false);
  assert.equal(countsAsView('Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)'), false);
  assert.equal(countsAsView('Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 HeadlessChrome/120.0 Safari/537.36'), false);
});

test('one view per viewer, profile and day', () => {
  const day = new Date('2026-12-02T10:00:00Z');
  assert.equal(recordProfileView('#TESTVIEW1', '1.2.3.4', CHROME, day), true);
  assert.equal(recordProfileView('#TESTVIEW1', '1.2.3.4', CHROME, day), false, 'a reload is not a second view');
  assert.equal(recordProfileView('#TESTVIEW1', '5.6.7.8', CHROME, day), true, 'someone else is');
  assert.equal(recordProfileView('#TESTVIEW2', '1.2.3.4', CHROME, day), true, 'another profile is');
  assert.equal(recordProfileView('#TESTVIEW1', '1.2.3.4', CHROME, new Date('2026-12-03T10:00:00Z')), true, 'the next day is');
});
