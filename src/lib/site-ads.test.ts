import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  ADSTERRA,
  INFOLINKS,
  adsAllowed,
  bannerDoc,
  bannerReady,
  isAdFree,
  isAppPage,
  nativeReady,
  needsConsent,
  showMessage,
  traceCountry,
} from '@/lib/site-ads';

test('the pages the app shows inside itself never carry an ad, in any language', () => {
  for (const p of ['/bubble/panel', '/de/bubble/panel/builds', '/bubble/test', '/fr/bubble/test', '/player/2PP/app', '/pt/player/2PP/app', '/daily-challenge/app', '/ru/daily-challenge/app']) {
    assert.equal(isAppPage(p), true, p);
    assert.equal(isAdFree(p), true, p);
  }
  for (const p of ['/privacy', '/tr/privacy']) {
    assert.equal(isAppPage(p), false, p);
    assert.equal(isAdFree(p), true, p);
  }
  for (const p of ['/', '/bubble', '/es/rewards', '/player/2PP', '/daily-challenge', '/bubble/panels', '/brawlers/shade']) {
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
  assert.equal(INFOLINKS.pid > 0, true);
  assert.equal(bannerReady({ key: '', src: '' }), false);
  assert.equal(bannerReady({ key: '0123456789abcdef0123456789abcdef', src: '//x/invoke.js' }), false);
  assert.equal(bannerReady({ key: '0123456789abcdef0123456789abcdef', src: 'https://x/invoke.js' }), true);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'container-abc123' }), true);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'abc' }), false);
  for (const unit of [ADSTERRA.top, ADSTERRA.rectangle]) {
    if (unit.key || unit.src) assert.equal(bannerReady(unit), true, unit.key);
  }
  if (ADSTERRA.native.src || ADSTERRA.native.container) assert.equal(nativeReady(ADSTERRA.native), true);
});

test("a banner's frame holds only its own options and script", () => {
  const doc = bannerDoc({ key: 'abc', src: 'https://x/abc/invoke.js', width: 320, height: 50 });
  assert.match(doc, /atOptions=\{"key":"abc","format":"iframe","height":50,"width":320,"params":\{\}\};/);
  assert.match(doc, /<script src="https:\/\/x\/abc\/invoke\.js"><\/script>/);
});
