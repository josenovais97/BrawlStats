import assert from 'node:assert/strict';
import { test } from 'node:test';

import { carryForward, liveSeasonNumber, parseMapPool, parseSeasons, runningSeason, type ResolvedSeason } from '@/lib/ranked-seasons';

/* The wiki's Ranked page as of 2026-10-15, trimmed: the one-line-per-row
 * layout, a footnote on a date, a mode cell wrapped onto its own line, and a
 * brawler whose name has a dot in it. */
const NEW_LAYOUT = `==Maps===
{|class="mw-collapsible"
!colspan=9 style=background-color:#444|Active maps (Season 50)
|-
|[[File:Gem Grab.png|65xpx|link=Gem Grab]]
|width=130px|[[File:Double Swoosh-Map.png|x150px]]<br>[[Double Swoosh]]
|width=130px|[[File:Gem Fort-Map.png|x150px]]<br>[[Gem Fort]]
|-
|[[File:Brawl Ball.png|65xpx|link=Brawl Ball]]<div>FEATURED!</div>
|[[File:Beach Ball-Map.png|x150px]]<br>[[Beach Ball]]
|}

==Trial Brawlers==
{|class="article-table mw-collapsible"
!#||Start date||Trial Brawlers||Featured{{br}}
|50||October 15, 2026||[[File:Pearl1-pfp.png|x41px|link=Pearl]][[File:Byron1-pfp.png|x41px|link=Byron]][[File:Sirius1-pfp.png|x41px|link=Sirius]]||[[File:Brawl Ball.png|x41px|link=Brawl Ball]]{{br}}
|49||September 17, 2026<ref>On September 22, Pierce was replaced by [[Amber]] as a maxed Brawler</ref>||[[File:Ash1-pfp.png|x41px|link=Ash]][[File:Mortis1-pfp.png|x41px|link=Mortis]][[File:Pierce1-pfp.png|x41px|link=Pierce]]||[[File:Hot Zone.png|x41px|link=Hot Zone]]{{br}}
|47||July 16, 2026||[[File:Berry1-pfp.png|x41px|link=Berry]][[File:Tara1-pfp.png|x41px|link=Tara]][[File:Meg1-pfp.png|x41px|link=Meg]]||
[[File:Gem Grab.png|x41px|link=Gem Grab]]{{br}}
|34||June 19, 2025||[[File:Frank1-pfp.png|x41px|link=Frank]][[File:Mr. P1-pfp.png|x41px|link=Mr. P]][[File:Cordelius1-pfp.png|x41px|link=Cordelius]]||[[File:Heist.png|x41px|link=Heist]]{{br}}
|}

==Modifiers==
`;

/* The layout before 2026-10: rows separated by |-, "Portrait" files. */
const OLD_LAYOUT = `==Trial Brawlers==
{|class="article-table"
|-
|48||August 20, 2026||[[File:Trunk Portrait.png|x41px|link=Trunk]][[File:Willow Portrait.png|x41px|link=Willow]][[File:Kaze Portrait.png|x41px|link=Kaze]]||
[[File:Brawl Ball.png|x41px|link=Brawl Ball]]
|-
|47||July 16, 2026||[[File:Berry Portrait.png|x41px|link=Berry]][[File:Tara Portrait.png|x41px|link=Tara]][[File:Meg Portrait.png|x41px|link=Meg]]||
|}
`;

test('reads the one-line-per-row trial table (October 2026 layout)', () => {
  const seasons = parseSeasons(NEW_LAYOUT);
  assert.deepEqual(seasons.map((s) => s.number), [34, 47, 49, 50]);
  const s50 = seasons.at(-1)!;
  assert.equal(s50.startsOn, '2026-10-15');
  assert.deepEqual(s50.trialBrawlers, ['Pearl', 'Byron', 'Sirius']);
  assert.equal(s50.featuredMode, 'Brawl Ball');
});

test('a footnote on the date neither hides the row nor adds to it', () => {
  const s49 = parseSeasons(NEW_LAYOUT).find((s) => s.number === 49)!;
  assert.deepEqual(s49.trialBrawlers, ['Ash', 'Mortis', 'Pierce']);
  assert.equal(s49.featuredMode, 'Hot Zone');
});

test('a wrapped mode cell and a dotted name are read correctly', () => {
  const seasons = parseSeasons(NEW_LAYOUT);
  assert.equal(seasons.find((s) => s.number === 47)!.featuredMode, 'Gem Grab');
  const s34 = seasons.find((s) => s.number === 34)!;
  assert.deepEqual(s34.trialBrawlers, ['Frank', 'Mr. P', 'Cordelius']);
  assert.equal(s34.featuredMode, 'Heist');
});

test('still reads the older |- layout with Portrait files', () => {
  const seasons = parseSeasons(OLD_LAYOUT);
  assert.deepEqual(seasons.map((s) => [s.number, s.trialBrawlers.join(',')]), [
    [47, 'Berry,Tara,Meg'],
    [48, 'Trunk,Willow,Kaze'],
  ]);
  assert.equal(seasons[1].featuredMode, 'Brawl Ball');
});

test('the map pool parses despite the "==Maps===" heading', () => {
  const { season, pool } = parseMapPool(NEW_LAYOUT);
  assert.equal(season, 50);
  assert.deepEqual(pool.find((p) => p.mode === 'Gem Grab')?.maps, ['Double Swoosh', 'Gem Fort']);
});

/* The wiki's table as of 2026-12-17: every picture a {{png}} template, six
 * trial brawlers, the mode cell gone from the newest rows. */
const PNG_LAYOUT = `==Maps===
{|class="mw-collapsible" style="font-weight:bold;text-align:center"
!colspan=9 style=background-color:#444|Active maps (Ranked Season 52)
|-
|[[File:Gem Grab.png|65xpx|link=Gem Grab]]
|width=130px|[[File:Double Swoosh-Map.png|x150px]]<br>[[Double Swoosh]]
|}

==Trial Brawlers==
{|class="article-table mw-collapsible" style="text-align:center"
!#||Start date||Trial Brawlers||{{br}}
|52||December 17, 2026||colspan=2|{{png|Edgar1-pfp|41}}{{png|Pam1-pfp|41}}{{png|Janet1-pfp|41}}{{png|Clancy1-pfp|41}}{{png|Sandy1-pfp|41}}{{png|Draco1-pfp|41}}{{br}}
|51||November 19, 2026||colspan=2|{{png|Frank1-pfp|41}}{{png|Bonnie1-pfp|41}}{{png|Mico1-pfp|41}}{{png|Max1-pfp|41}}{{png|Spike1-pfp|41}}{{png|Amber1-pfp|41}}{{br}}
|50||October 15, 2026<ref>On November 3, [[Bull]], [[Melodie]], and [[Squeak]] were also added as maxed Brawlers</ref>||{{png|Pearl1-pfp|41}}{{png|Byron1-pfp|41}}{{png|Sirius1-pfp|41}}||{{png|Brawl Ball|41}}{{br}}
|43||March 19, 2026||{{png|Larry & Lawrie1-pfp|41}}{{png|Doug1-pfp|41}}{{png|Cordelius1-pfp|41}}||{{png|Brawl Ball|41}}{{br}}
|34||June 19, 2025||{{png|Frank1-pfp|41}}{{png|Mr. P1-pfp|41}}{{png|Cordelius1-pfp|41}}||{{png|Heist|41}}{{br}}
|}
`;

test('reads the {{png}} table of December 2026, six trial brawlers and no mode', () => {
  const seasons = parseSeasons(PNG_LAYOUT);
  assert.deepEqual(seasons.map((s) => s.number), [34, 43, 50, 51, 52]);
  const s52 = seasons.at(-1)!;
  assert.equal(s52.startsOn, '2026-12-17');
  assert.deepEqual(s52.trialBrawlers, ['Edgar', 'Pam', 'Janet', 'Clancy', 'Sandy', 'Draco']);
  assert.equal(s52.featuredMode, undefined);
  const s50 = seasons.find((s) => s.number === 50)!;
  assert.deepEqual(s50.trialBrawlers, ['Pearl', 'Byron', 'Sirius']);
  assert.equal(s50.featuredMode, 'Brawl Ball');
  assert.deepEqual(seasons.find((s) => s.number === 43)!.trialBrawlers, ['Larry & Lawrie', 'Doug', 'Cordelius']);
  assert.deepEqual(seasons.find((s) => s.number === 34)!.trialBrawlers, ['Frank', 'Mr. P', 'Cordelius']);
  assert.equal(parseMapPool(PNG_LAYOUT).season, 52);
});

const day = (iso: string) => new Date(`${iso}T12:00:00Z`);

test('the live season is the current one, or carried forward while the wiki lags', () => {
  const fifty = { number: 50, startsOn: '2026-10-15', endsOn: '2026-11-19' } as ResolvedSeason;
  assert.equal(liveSeasonNumber({ current: fifty, latest: fifty }, day('2026-12-17')), 50);
  assert.equal(liveSeasonNumber({ current: null, latest: fifty }, day('2026-11-19')), 51);
  // The wiki a whole season behind: 52 on its first day, not 51 (2026-12-17).
  assert.equal(liveSeasonNumber({ current: null, latest: fifty }, day('2026-12-16')), 51);
  assert.equal(liveSeasonNumber({ current: null, latest: fifty }, day('2026-12-17')), 52);
  assert.equal(liveSeasonNumber({ current: null, latest: fifty }, day('2027-01-21')), 53);
  assert.equal(liveSeasonNumber({ current: null, latest: null }), null);
  assert.equal(liveSeasonNumber(null), null);
});

test('the running season has dates while the wiki lags', () => {
  const fifty = { number: 50, startsOn: '2026-10-15', endsOn: '2026-11-19', brawlers: [] } as unknown as ResolvedSeason;
  assert.equal(runningSeason({ current: fifty, latest: fifty }), fifty);
  assert.deepEqual(runningSeason({ current: null, latest: fifty }, day('2026-11-20')), { number: 51, startsOn: '2026-11-19', endsOn: '2026-12-17', brawlers: [] });
  assert.deepEqual(runningSeason({ current: null, latest: fifty }, day('2026-12-17')), { number: 52, startsOn: '2026-12-17', endsOn: '2027-01-21', brawlers: [] });
  assert.equal(runningSeason({ current: null, latest: { ...fifty, endsOn: null } }), null);
  assert.equal(runningSeason(null), null);
});

test('carrying a season forward gives the running one and the one before it', () => {
  const fifty = { number: 50, from: '2026-10-15', to: '2026-11-19' };
  assert.deepEqual(carryForward(fifty, '2026-11-01'), { now: fifty, last: null });
  assert.deepEqual(carryForward(fifty, '2026-12-17'), {
    now: { number: 52, from: '2026-12-17', to: '2027-01-21' },
    last: { number: 51, from: '2026-11-19', to: '2026-12-17' },
  });
});
