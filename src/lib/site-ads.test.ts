import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  ADSTERRA,
  adsAllowed,
  houseCard,
  isAdFree,
  isAppPage,
  looksAutomated,
  nativeReady,
  needsConsent,
  showMessage,
  traceCountry,
} from '@/lib/site-ads';

test('only the pages the app shows inside itself go without ads, in any language', () => {
  for (const p of ['/bubble/panel', '/de/bubble/panel/builds', '/player/2PP/app', '/pt/player/2PP/app', '/daily-challenge/app', '/ru/daily-challenge/app', '/giveaway/app', '/fr/giveaway/app', '/bubble/overlay']) {
    assert.equal(isAppPage(p), true, p);
    assert.equal(isAdFree(p), true, p);
  }
  for (const p of ['/', '/bubble', '/bubble/test', '/privacy', '/tr/privacy', '/es/rewards', '/player/2PP', '/daily-challenge', '/bubble/panels', '/brawlers/shade']) {
    assert.equal(isAdFree(p), false, p);
  }
});

test('Europe is asked first; the country wins over the time zone', () => {
  assert.equal(needsConsent('PT', 'America/Sao_Paulo'), true);
  assert.equal(needsConsent('GB', 'UTC'), true);
  assert.equal(needsConsent('BR', 'Europe/Lisbon'), false);
  assert.equal(needsConsent('US', 'America/New_York'), false);
  // No country: a European time zone counts as Europe.
  assert.equal(needsConsent(null, 'Europe/Berlin'), true);
  assert.equal(needsConsent(null, 'Atlantic/Madeira'), true);
  assert.equal(needsConsent('XX', 'Europe/Paris'), true);
  assert.equal(needsConsent(null, 'America/Mexico_City'), false);
});

test("the country is read from Cloudflare's trace", () => {
  assert.equal(traceCountry('fl=1\nh=brawlzone.net\nloc=DE\ntls=TLSv1.3\n'), 'DE');
  assert.equal(traceCountry(''), null);
  assert.equal(traceCountry('<html>loc=DE</html>'), null);
});

test('nothing loads in Europe without a yes; elsewhere the notice shows once', () => {
  assert.equal(adsAllowed(true, null), false);
  assert.equal(adsAllowed(true, 'no'), false);
  assert.equal(adsAllowed(true, 'seen'), false);
  assert.equal(adsAllowed(true, 'yes'), true);
  assert.equal(adsAllowed(false, null), true);
  assert.equal(showMessage(true, null), true);
  assert.equal(showMessage(true, 'seen'), true);
  assert.equal(showMessage(true, 'yes'), false);
  assert.equal(showMessage(false, null), true);
  assert.equal(showMessage(false, 'seen'), false);
});

test('ad units: empty ones stay off, filled ones are well formed', () => {
  assert.equal(nativeReady({ src: '', container: '' }), false);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'container-abc123' }), true);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'abc' }), false);
  assert.equal(nativeReady({ src: '//x/invoke.js', container: 'container-abc123' }), false);
  assert.equal(nativeReady(ADSTERRA.nativeTop), true);
});

test('each native slot has its own div, or two on a page would fight over it', () => {
  const ids = [ADSTERRA.native, ADSTERRA.nativeTop, ADSTERRA.nativeMid].filter(nativeReady).map((u) => u.container);
  assert.equal(new Set(ids).size, ids.length);
});

test('no ads for a browser nobody is looking at', () => {
  const linux = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36';
  const phone = 'Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36';
  const windows = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36';
  assert.equal(looksAutomated(linux, false, 0), true);
  // Chrome on a phone asking for the desktop site.
  assert.equal(looksAutomated(linux, false, 5), false);
  assert.equal(looksAutomated(phone, false, 5), false);
  assert.equal(looksAutomated(windows, false, 0), false);
  assert.equal(looksAutomated(windows, true, 0), true);
});

test('our own card: the app on Android, Instagram elsewhere and where the page already leads with the app', () => {
  const android = 'Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36';
  const iphone = 'Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/19.0 Mobile/15E148 Safari/604.1';
  for (const p of ['/ranked', '/pt/ranked', '/brawlers/shade', '/maps', '/de/giveaway', '/bubble/test']) assert.equal(houseCard(p, android), 'bubble', p);
  for (const p of ['/', '/pt', '/rewards', '/fr/rewards', '/bubble', '/ru/bubble']) assert.equal(houseCard(p, android), 'instagram', p);
  assert.equal(houseCard('/ranked', iphone), 'instagram');
});
