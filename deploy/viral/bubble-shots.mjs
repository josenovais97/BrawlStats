// The Bubble panel on a video's map, once per rank (2026-12-15): the real page
// the app opens, photographed for the Short's ending (BubbleEnd.tsx).
//   node bubble-shots.mjs <render dir>   with plan.json (its `app`: map, mode,
//   shots) already there; writes public/app/*.png and app.line into the plan.
// The player is made up and owns every brawler. Exits 1 when the panel does
// not show that map's picks at a rank, and the video keeps its old ending.
import fs from 'node:fs';
import { createRequire } from 'node:module';
const { chromium } = createRequire('/pw/')('playwright');

const dir = process.argv[2];
const BASE = process.env.BASE || 'https://brawlzone.net';
const plan = JSON.parse(fs.readFileSync(`${dir}/plan.json`, 'utf8'));
const { map, mode, shots } = plan.app;
const RANK = { pro: 'Masters+', legendary: 'Legendary', mythic: 'Mythic' };
const TAG = '9LQ2VPYC8';
fs.mkdirSync(`${dir}/public/app`, { recursive: true });

const art = await (await fetch(`${BASE}/api/bubble/brawlers?lang=en`)).json();
const brawlers = art.brawlers.map((b) => ({ id: b.id, power: 11, hypercharge: true }));
const browser = await chromium.launch({ args: ['--font-render-hinting=none'] });
try {
  const ctx = await browser.newContext({
    viewport: { width: 460, height: 327 }, deviceScaleFactor: 2.5, hasTouch: true, isMobile: true, locale: 'en-US',
    userAgent: 'Mozilla/5.0 (Linux; Android 14; Pixel 7; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36 BrawlZoneBubble/2.0',
  });
  await ctx.addInitScript((tag) => {
    localStorage.setItem('brawlzone-bubble-tag', tag);
    localStorage.setItem('brawlzone-bubble-filter', 'owned');
    localStorage.setItem('brawlzone.bubble.tab', 'meta');
    window.BrawlZoneApp = { head: (j) => { window.__said = j; } };
    document.documentElement?.setAttribute('data-hd', '1');
  }, TAG);
  const page = await ctx.newPage();
  page.setDefaultTimeout(20000);
  await page.route('**/api/bubble/roster**', (r) => r.fulfill({ json: { tag: TAG, name: 'Bot', iconUrl: null, brawlers } }));
  await page.route('**/battlelog**', (r) => r.fulfill({ json: { items: [] } }));
  await page.goto(`${BASE}/bubble/panel?app=bubble#v=68&s=play&hd=1&th=gold`, { waitUntil: 'domcontentloaded', timeout: 60000 });
  await page.getByText('Change', { exact: true }).first().waitFor();
  await page.waitForTimeout(2500);
  const change = () => page.getByText('Change', { exact: true }).first().click();
  await change();
  await page.getByRole('button', { name: new RegExp(`^${mode}$`, 'i') }).first().click();
  await page.locator('[aria-label="Map"] button').filter({ hasText: new RegExp(`^${map.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) }).first().click();
  await page.waitForTimeout(1200);
  for (const s of shots) {
    await change();
    await page.waitForTimeout(400);
    await page.getByRole('button', { name: RANK[s.rank], exact: true }).first().click();
    await page.waitForTimeout(1500);
    const text = await page.evaluate(() => document.body.innerText);
    if (!text.includes(map) || !text.includes(RANK[s.rank].replace('+', '')) || (text.match(/\d\d\.\d%/g) || []).length < 8)
      throw new Error(`the panel does not show ${map} at ${s.rank}: ${text.slice(0, 300)}`);
    await page.screenshot({ path: `${dir}/public/${s.img}` });
  }
  const said = JSON.parse((await page.evaluate(() => window.__said)) || '{}');
  // Never the tag: made up here, but it could be somebody's.
  plan.app.line = (said.line || []).map((p) => p[0]).filter((x) => !x.includes('#')).join('  ·  ') || 'Owned';
  fs.writeFileSync(`${dir}/plan.json`, JSON.stringify(plan));
  console.log(`panel photographed: ${map}, ${shots.map((s) => s.rank).join(', ')} (${plan.app.line})`);
} finally {
  await browser.close();
}
