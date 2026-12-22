// The Bubble panel for a "Stuck in Ranked?" Short (2026-12-22): the real page
// the app opens, on the episode's map at Mythic, photographed, and the picks it
// lists read off the page, so the video names the panel's own best pick.
//   node stuck-shots.mjs <render dir>   with <dir>/pick.json ({map, mode});
//   writes <dir>/app-mythic.png and <dir>/panel.json ({w, h, rows: [{name,
//   wr, battles, box}]}, boxes in the picture's pixels).
// The player is made up and owns every brawler, as in bubble-shots.mjs. Exits
// 1 when the panel does not show that map's picks at Mythic.
import fs from 'node:fs';
import { createRequire } from 'node:module';
const { chromium } = createRequire('/pw/')('playwright');

const dir = process.argv[2];
const BASE = process.env.BASE || 'https://brawlzone.net';
const { map, mode } = JSON.parse(fs.readFileSync(`${dir}/pick.json`, 'utf8'));
const TAG = '9LQ2VPYC8';
// The panel's share of the phone in the owner's recording (808 x 652 under
// the bar), at the scale bubble-shots.mjs uses.
const VIEW = { width: 460, height: 371 }, DPR = 2.5;

const art = await (await fetch(`${BASE}/api/bubble/brawlers?lang=en`)).json();
const brawlers = art.brawlers.map((b) => ({ id: b.id, power: 11, hypercharge: true }));
const browser = await chromium.launch({ args: ['--font-render-hinting=none'] });
try {
  const ctx = await browser.newContext({
    viewport: VIEW, deviceScaleFactor: DPR, hasTouch: true, isMobile: true, locale: 'en-US',
    userAgent: 'Mozilla/5.0 (Linux; Android 14; Pixel 7; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36 BrawlZoneBubble/2.0',
  });
  await ctx.addInitScript((tag) => {
    localStorage.setItem('brawlzone-bubble-tag', tag);
    localStorage.setItem('brawlzone-bubble-filter', 'owned');
    localStorage.setItem('brawlzone.bubble.tab', 'meta');
    window.BrawlZoneApp = { head: () => {} };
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
  await change();
  await page.waitForTimeout(400);
  await page.getByRole('button', { name: 'Mythic', exact: true }).first().click();
  await page.waitForTimeout(1800);
  const text = await page.evaluate(() => document.body.innerText);
  if (!text.includes(map) || !text.includes('Mythic') || (text.match(/\d\d\.\d%/g) || []).length < 8)
    throw new Error(`the panel does not show ${map} at Mythic: ${text.slice(0, 300)}`);
  const rows = (await page.$$eval('ol li.bz-panel', (els) => els.slice(0, 8).map((el) => {
    const r = el.getBoundingClientRect();
    return { text: el.innerText, x: r.x, y: r.y, w: r.width, h: r.height };
  }))).map((r) => {
    const lines = r.text.split('\n').map((s) => s.trim()).filter(Boolean);
    const wr = r.text.match(/(\d{1,3}\.\d)%/), battles = r.text.match(/([\d,.]+)\s+battles/);
    return {
      name: lines.find((s) => /[A-Za-z]/.test(s) && !/battles|%/.test(s)) || '',
      wr: wr ? Number(wr[1]) : null,
      battles: battles ? Number(battles[1].replace(/[,.]/g, '')) : null,
      box: { x: r.x * DPR, y: r.y * DPR, w: r.w * DPR, h: r.h * DPR },
    };
  });
  if (rows.length < 3 || rows.some((r) => !r.name || r.wr === null)) throw new Error(`could not read the picks: ${JSON.stringify(rows).slice(0, 300)}`);
  await page.screenshot({ path: `${dir}/app-mythic.png` });
  fs.writeFileSync(`${dir}/panel.json`, JSON.stringify({ w: VIEW.width * DPR, h: VIEW.height * DPR, rows }));
  console.log(`panel photographed: ${map} at Mythic, first ${rows.slice(0, 3).map((r) => `${r.name} ${r.wr}% (${r.battles})`).join(', ')}`);
} finally {
  await browser.close();
}
