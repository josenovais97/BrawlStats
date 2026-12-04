import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  ADSTERRA,
  INFOLINKS,
  RAIL_MIN_WIDTH_PX,
  RAIL_QUERY,
  WIDE_TOP_PX,
  adsAllowed,
  bannerDoc,
  bannerReady,
  isAdFree,
  isAppPage,
  nativeReady,
  needsConsent,
  popunderDue,
  POPUNDER_GAP_MS,
  showMessage,
  traceCountry,
} from '@/lib/site-ads';

test('only the pages the app shows inside itself go without ads, in any language', () => {
  for (const p of ['/bubble/panel', '/de/bubble/panel/builds', '/player/2PP/app', '/pt/player/2PP/app', '/daily-challenge/app', '/ru/daily-challenge/app']) {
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
  assert.equal(INFOLINKS.pid > 0, true);
  assert.equal(bannerReady({ key: '', src: '' }), false);
  assert.equal(bannerReady({ key: '0123456789abcdef0123456789abcdef', src: '//x/invoke.js' }), false);
  assert.equal(bannerReady({ key: '0123456789abcdef0123456789abcdef', src: 'https://x/invoke.js' }), true);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'container-abc123' }), true);
  assert.equal(nativeReady({ src: 'https://x/invoke.js', container: 'abc' }), false);
  for (const unit of [ADSTERRA.top, ADSTERRA.rectangle, ADSTERRA.leaderboard, ADSTERRA.rail]) {
    assert.equal(bannerReady(unit), true, unit.key);
  }
  assert.equal(nativeReady(ADSTERRA.native), true);
});

test('the wide banners only show where they fit', () => {
  // main: 72rem column, 24px side padding from 640px up.
  assert.equal(ADSTERRA.leaderboard.width + 2 * 24 <= WIDE_TOP_PX, true);
  assert.equal(ADSTERRA.top.width + 2 * 16 <= WIDE_TOP_PX, true);
  assert.equal(1152 + 2 * (ADSTERRA.rail.width + 16) <= RAIL_MIN_WIDTH_PX, true);
  assert.equal(RAIL_QUERY.includes(`${RAIL_MIN_WIDTH_PX}px`), true);
});

test("a banner's frame holds only its own options and script", () => {
  const doc = bannerDoc({ key: 'abc', src: 'https://x/abc/invoke.js', width: 320, height: 50 });
  assert.match(doc, /atOptions=\{"key":"abc","format":"iframe","height":50,"width":320,"params":\{\}\};/);
  assert.match(doc, /<script data-cfasync="false" src="https:\/\/x\/abc\/invoke\.js" onerror="window\.__bzBlocked=true"><\/script>/);
});

test('the popunder is armed at most once a day per visitor', () => {
  const now = Date.parse('2026-12-04T13:00:00Z');
  const h = 60 * 60 * 1000;
  assert.equal(POPUNDER_GAP_MS, 24 * h);
  assert.equal(popunderDue(null, now), true);
  assert.equal(popunderDue(now - 23 * h, now), false);
  assert.equal(popunderDue(now - 24 * h, now), true);
  // A clock put back, or junk in storage, must not block it for good.
  assert.equal(popunderDue(now + 48 * h, now), true);
  assert.equal(popunderDue(Number('x'), now), true);
  assert.match(ADSTERRA.popunder.src, /^https:\/\//);
});
