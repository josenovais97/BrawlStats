/**
 * The Android app's latest release, in one place.
 *
 * Google Play is the only place to get the app since 2026-11-26 (owner: "stop
 * offering the apk"; about 4 people used the site build against ~60 on Play).
 * The site no longer serves an APK: `/downloads/*` redirects to the Play
 * listing (next.config.ts), and the panel tells an older site build that its
 * updates now come from Play, which installs over it (same signing key).
 *
 * Bump `version`, `versionCode` and `released` when a release reaches Play:
 * the panel's update line, the changelog and the Discord announcement read
 * them.
 */
export const BUBBLE_APP = {
  /** Matches `versionName` in the app's build.gradle.kts. */
  version: '2.7.1',
  /** Matches `versionCode`; Android upgrades compare this, not the name. */
  versionCode: 77,
  /** Android 8.0. Matches `minSdk = 26`. */
  minAndroid: '8.0',
  released: '2026-12-31',
} as const;

/** One shipped version and what changed in it. */
export interface BubbleRelease {
  version: string;
  versionCode: number;
  date: string;
  changes: string[];
}

/**
 * What changed, newest first.
 *
 * Lives here rather than in the app because the app cannot be updated to tell
 * you about the update — whatever is installed is by definition the version
 * that does not know. The panel is a web view of this site, so the changelog
 * reaches an out-of-date install the moment the site deploys, which is exactly
 * the property a changelog needs and an APK cannot have.
 *
 * `versionCode` is what the update check compares. Android upgrades on that
 * number, not on the name, so it is the one that has to be right.
 */
export const BUBBLE_CHANGELOG: BubbleRelease[] = [
  {
    version: '2.7.1',
    versionCode: 77,
    date: '2026-12-31',
    changes: [
      "Draft bar: tap the arrow to see more picks.",
      "Stats bar: drag it onto the X to close it.",
      "Player Cards: you and a friend are compared on the same days.",
      "Friends' cards count more of their games.",
      "Available on more devices.",
    ],
  },
  {
    version: '2.7',
    versionCode: 75,
    date: '2026-12-30',
    changes: [
      "Stats bar: your elo, today's record and K/D over the game. Free.",
      "Supporters: record your games, with your stats on the video.",
      "Draft reader: one tap brings it back if Android stops it, and see how your drafts went.",
      "Home shows the best picks for the map you played last.",
      "Player Cards count Ranked games only.",
    ],
  },
  {
    version: '2.6',
    versionCode: 74,
    date: '2026-12-28',
    changes: [
      "Best picks for every Ranked map, on Home.",
      "After a loss, see who would have been a better pick.",
      "Draft reader (Supporters): why each pick is good, a word on your own pick, and it starts with one tap.",
      "Battle stats for 7 or 30 days, by brawler, map and rival.",
      "Shorter, cleaner pages.",
    ],
  },
  {
    version: '2.4',
    versionCode: 72,
    date: '2026-12-21',
    changes: [
      "Draft reader (beta) for Supporters: the bubble fills in bans and picks by itself.",
      "Rank-up card on Season: share the moment you reach a new rank.",
      "Season goal: pick a rank and see the wins a day it takes.",
      "New Bubble button: start only the bubble, without the game.",
      "Panel: buffs and nerfs marked, and your build checked against the best one.",
    ],
  },
  {
    version: '2.2',
    versionCode: 70,
    date: '2026-12-17',
    changes: [
      "Weekly Outdraft: the same 5 maps for everyone. Compare points with your friends.",
      "Redraft a loss: swap one pick and see how your chance changes.",
      "Brawler and map levels: win, and frames go from Bronze to Diamond.",
      "Outdraft the Bubble: ban and pick against the app.",
      "Your whole club ranked by elo, on Squad.",
      "Snow on the bubble and a free ring until January 6.",
      "Supporters: brawler and map frames that shine.",
      "Fixed a freeze when opening the app.",
    ],
  },
  {
    version: '2.0',
    versionCode: 68,
    date: '2026-12-15',
    changes: [
      "Player Card: how good you are in six numbers, next to your friends' cards.",
      "The Climb: the road of ranks with your squad on it.",
      "More picks and bans on screen when you open the bubble in a draft.",
      "A calendar of every day you played, and matches show who you've met before.",
      "New app icon, app colors and a card widget.",
      "Bubble Supporter keeps every game, with moving card foils, 4 more app colors and 7 more icons.",
    ],
  },
  {
    version: '1.51',
    versionCode: 65,
    date: '2026-12-11',
    changes: [
      "Battle History: your Ranked and trophy matches with full stats, and your friends' too.",
      "Coach: lost a 3v3? See which of your brawlers was the better pick, and why.",
      "Home, Season, Squad and Settings, all redesigned.",
      "Daily puzzles, and a daily gift for watching a short video.",
      "Every ring redrawn. Supporters get Phoenix, Diamond and Eclipse, 2 new themes and 3 new win effects.",
    ],
  },
  {
    version: '1.46',
    versionCode: 59,
    date: '2026-12-01',
    changes: [
      "Bubble Supporter: one purchase removes the banner and adds a Supporter ring, two themes, double Bubble Pass XP and room for 15 friends.",
      "The app's own screens show one small banner. The bubble, its panel and the widgets have no ads.",
    ],
  },
  {
    version: '1.45',
    versionCode: 58,
    date: '2026-11-26',
    changes: [
      "Your K/D, kills and damage: on Home, in Season, in Squad and on the rank widget.",
      "Season: this one and the last, with your stats next to others at your rank and your brawlers by K/D or wins.",
      "A card to share for each season.",
      "Squad: the week by wins, K/D or kills, and a duel card with any friend.",
      "Home: your last five games, Coach and your next quests.",
      "Shorter Settings, and pull down to refresh.",
    ],
  },
  {
    version: '1.44',
    versionCode: 57,
    date: '2026-11-24',
    changes: [
      "Notifications open the right screen in the app instead of starting Brawl Stars.",
      "A recap when you stop playing: wins, losses, elo, Star Player, MVP and best run.",
      "Season Wrapped and the other cards open on screen first, with a Share button.",
      "Roast my account works in the app.",
      "Bubble Pass counts every mode, and friend suggestions skip one-match strangers.",
    ],
  },
  {
    version: '1.43',
    versionCode: 56,
    date: '2026-11-23',
    changes: [
      "Bubble Pass: free weekly quests that unlock rings for your bubble, and a legendary ring every week.",
      "A new look with Home, Season, Squad and Settings tabs, and a Play button that starts the bubble and opens the game.",
      "Today's games, your last game and what wins for you by hour, brawler and mode.",
      "The draft board shows your chance to win as you pick.",
      "Choose which notifications you get, with quiet hours.",
    ],
  },
  {
    version: '1.42',
    versionCode: 55,
    date: '2026-11-20',
    changes: [
      "Squad feed: rank-ups, streaks and weekly awards for you and your friends. React with emoji.",
      "Free reward alerts: a notification the moment a new free reward appears, and home-screen widgets for rewards, the meta and your rank.",
      "Ask Bubble: ask about any brawler, map or mode, by text or voice.",
      "Invite friends, race them in the weekly duel and see who's playing now.",
      "Your season graph, personal records and this season vs last.",
      "Roast your account and share it. Bubble themes, and any brawler as your bubble's face.",
    ],
  },
  {
    version: '1.30',
    versionCode: 52,
    date: '2026-10-16',
    changes: [
      "Ready for Android 16: the app screen now fits around the status bar, the navigation bar and the keyboard on newer phones.",
      "A link to the privacy policy at the bottom of the app screen.",
      "The same app is now being tested on Google Play. Installing it from there later keeps your tag and settings.",
    ],
  },
  {
    version: '1.29',
    versionCode: 50,
    date: '2026-10-14',
    changes: [
      'Two accounts? Every tag you use is saved, and the app shows the others under \u201cSwitch account\u201d: one tap swaps, a long press forgets one.',
    ],
  },
  {
    version: '1.28',
    versionCode: 49,
    date: '2026-10-12',
    changes: [
      'Make the bubble yours: choose its size, how faint it gets when you leave it alone, and whether it tucks half off the edge. A touch always brings it straight back.',
      'The app now speaks your language: all 22 languages of the game, with a flag picker at the top. The app and this panel share one language setting.',
      '\u201cWhat to upgrade next\u201d comes in your language too, with brawler and mode names as the game writes them.',
    ],
  },
  {
    version: '1.27',
    versionCode: 48,
    date: '2026-10-09',
    changes: [
      'A new look: chunky 3D buttons, bold display type and game-style panels throughout the app.',
      'The bubble wears your own player icon once your tag is set (open the app once after updating).',
    ],
  },
  {
    version: '1.26',
    versionCode: 47,
    date: '2026-10-09',
    changes: [
      'Set-up is easier: until your player tag is added, the app says what it unlocks and takes you straight to the field.',
      'The panel filter is a clear choice now: All my brawlers, Power 11 only, or Power 11 + hypercharge, each with what it does and how many brawlers it leaves.',
    ],
  },
  {
    version: '1.25',
    versionCode: 46,
    date: '2026-10-07',
    changes: [
      'The panel opens instantly. It used to load the page again on every tap, so it opened on a spinner mid-draft; it now keeps the page between opens and starts loading as soon as the bubble appears.',
      'No signal? The panel shows the last saved list, marked \u201cOffline\u201d, instead of an error.',
      'Each mode chip carries the mode\u2019s own icon, the badge the game shows in the corner of the draft.',
    ],
  },
  {
    version: '1.24',
    versionCode: 41,
    date: '2026-09-30',
    changes: [
      'The three counts are the filter now. Tap owned, power 11 or hypercharge and the tile lights up \u2014 so the number the panel is using is the one you can see, instead of something to work out from two switches.',
      'Those two switches are gone with it. They encoded three settings in four combinations, and the spare one was impossible: a hypercharge cannot be unlocked below power 11, so \u201chypercharge without power 11\u201d had to be quietly rewritten every time it was set.',
      'The tag box has a label, and the filter says in words what it is doing underneath the tiles.',
    ],
  },
  {
    version: '1.19',
    versionCode: 40,
    date: '2026-09-30',
    changes: [
      'The account tiles use the game\u2019s own art: the brawler mark on what you own, the power 11 badge, the hypercharge symbol, and a trophy beside your count. A number under an icon you already recognise reads faster than a number under a word.',
    ],
  },
  {
    version: '1.18',
    versionCode: 39,
    date: '2026-09-30',
    changes: [
      'The app screen is rebuilt. State and action share one card instead of four stacked full-width blocks, Stop and Quick Settings sit side by side, and the screen ends on a footer rather than stopping mid-list.',
      'Your tag now resolves to a name and your player icon, with the counts each filter produces — owned, power 11, hypercharged. A tag is a string nobody can check by reading it, and one wrong character is a valid tag belonging to a stranger whose only symptom is that every filter looks broken.',
    ],
  },
  {
    version: '1.17',
    versionCode: 38,
    date: '2026-09-30',
    changes: [
      'Pick and Ban tabs on every map. Pick is the list you already had, narrowed to what you can field. Ban is every brawler, whoever owns them, with how often it is actually taken here — because banning something nobody picks spends the ban for nothing.',
      'A third switch on the app screen: hide the brawlers you cannot use instead of greying them out. Off by default — greying keeps the tier counts honest and keeps a brawler you are one upgrade away from in view.',
    ],
  },
  {
    version: '1.16',
    versionCode: 37,
    date: '2026-09-30',
    changes: [
      'Add your player tag on the app screen and the panel marks what you can actually field. The tier list stops being a list of brawlers you might not own: anything you cannot take is dimmed, and each map names your best available pick.',
      'Two filters beside it — power 11 only, and power 11 with a hypercharge — for when a pick is only worth making at full strength.',
      'Your roster is read once a day and kept on the phone, so none of this costs anything mid-draft. Leave the tag blank and the panel behaves exactly as it did before.',
    ],
  },
  {
    version: '1.15',
    versionCode: 36,
    date: '2026-09-22',
    changes: [
      'A BrawlZone tile for Quick Settings: swipe down from inside the game and tap it to put the bubble up or take it down, without opening the app. Android 13 and up can add it with one tap from the app screen; older versions find it by editing Quick Settings.',
      'The notification has a Panel button, so the panel can be opened or closed from the shade when the bubble is under your thumb or behind the game’s own UI.',
    ],
  },
  {
    version: '1.14',
    versionCode: 35,
    date: '2026-09-21',
    changes: [
      'The draft scan is gone. It never worked reliably enough across phones to keep, and an app that asks to record your screen for a feature that does not work is worse than one that does not ask. The app no longer requests screen capture at all.',
      'The draft board stays: pick the map and enter the bans and picks by hand, and it ranks the remaining brawlers as before.',
      'Smaller and simpler for it — the text-recognition library is gone too.',
    ],
  },
  {
    version: '1.13',
    versionCode: 34,
    date: '2026-09-11',
    changes: [
      'The draft scan is back, rebuilt: each scan owns its result, so a slow scan can no longer overwrite the next one, and a result that arrives while the panel is closed is shown when it reopens.',
      'Every slot now says why it is what it is — read, empty, unknown, or covered by the panel — and a later scan corrects a misread in place without touching anything you typed in.',
      'The screen is found from the picture itself, including the map name plate, so black bars, insets and other screen shapes no longer read the wrong pixels.',
      'Diagnostics can export the exact frame a scan used, so a misread on your phone can be fixed without guessing.',
    ],
  },
  {
    version: '1.12',
    versionCode: 33,
    date: '2026-09-10',
    changes: [
      'The scan now finds the draft screen in the picture instead of assuming where it is, so it works the same on any screen size or shape rather than only the one it was measured on.',
    ],
  },
  {
    version: '1.11.3',
    versionCode: 32,
    date: '2026-09-10',
    changes: [
      'The scan now matches the screen it is capturing. A session started while the phone was a different shape kept producing frames of that shape, so everything was read from the wrong place — the timer instead of the map name, and picks in the wrong slots.',
    ],
  },
  {
    version: '1.11.2',
    versionCode: 31,
    date: '2026-09-10',
    changes: [
      'Ban artwork that a phone refuses to decode the preferred way now falls back instead of failing — which left the ban list empty with nothing to say why.',
      'Tapping Scan while the app is still loading shows the progress instead of asking to share your screen for a scan that could not run yet.',
    ],
  },
  {
    version: '1.11.1',
    versionCode: 30,
    date: '2026-09-10',
    changes: [
      'Bans are matched against their own artwork, which is decoded correctly now — transparent edges were being darkened twice, which affected the ban icons and nothing else.',
      'The app no longer reports itself ready to scan until the ban artwork has loaded too, instead of only the portraits.',
    ],
  },
  {
    version: '1.11',
    versionCode: 29,
    date: '2026-09-10',
    changes: [
      'Scanning no longer asks to share your screen over and over. Permission is a button you press, never something a scan asks for on its own, and it stops asking if Android keeps refusing.',
      'Loading the portraits is about eight times faster, and shows how far along it is.',
      'A scan can no longer run against a half-loaded set of portraits, which made recognition look unreliable when it was simply not ready.',
    ],
  },
  {
    version: '1.10',
    versionCode: 28,
    date: '2026-09-10',
    changes: [
      'Scanning is back, and the bans work for the first time — the game draws them from a different artwork set, which is why they never matched before.',
      'One tap reads the mode, the map, both teams\u2019 picks and all six bans, then scores the picks for that map.',
      'The recognition is now tested against real captures of a real draft on every build, instead of only on your phone.',
    ],
  },
  {
    version: '1.9.3',
    versionCode: 27,
    date: '2026-09-09',
    changes: [
      'Starting the bubble no longer asks to share your screen. That prompt fired on every start once it had been allowed.',
      'The update download now opens the installer itself when it finishes, instead of relying on a notification that may be switched off.',
    ],
  },
  {
    version: '1.9.2',
    versionCode: 26,
    date: '2026-09-09',
    changes: [
      'The app finally asks for notification permission. Without it the update download finished invisibly and the bubble\u2019s Stop control was hidden — both looked like features that did nothing.',
      'The download now says which folder the file landed in, so it is findable even with notifications turned off.',
    ],
  },
  {
    version: '1.9.1',
    versionCode: 25,
    date: '2026-09-09',
    changes: [
      'Allowing screen sharing could ask again, and again, forever. Android was destroying the permission screen before it could receive your answer.',
      'A second scan sometimes did nothing at all. One scan that never finished left the button jammed for the rest of the session.',
      'The Download button in this notice finally downloads. Every version until now was blocked by Android from opening it, silently.',
    ],
  },
  {
    version: '1.9',
    versionCode: 24,
    date: '2026-09-09',
    changes: [
      'The screen-capture prompt no longer interrupts a match. Once you have allowed it, it is asked as the bubble starts instead of on your first scan.',
      'The prompt can no longer be answered with "Share one app", which captured the wrong thing.',
      'The Download button in the update notice works. It was a dead button inside the app.',
    ],
  },
  {
    version: '1.8.5',
    versionCode: 23,
    date: '2026-09-09',
    changes: [
      'The map is read from the screen on the first scan, instead of only after you had confirmed it once.',
      'A map it still cannot place falls back to the old behaviour — pick it once and it is remembered.',
    ],
  },
  {
    version: '1.8.4',
    versionCode: 22,
    date: '2026-09-09',
    changes: [
      'Scanning recognised about one brawler in six. It now matches each brawler on the framing that suits it, and reads the picks on both teams.',
      'Bans are still left blank rather than guessed at — the game draws them with artwork nothing public matches. Tap one in and it is remembered.',
      'The update notice now says which version you have, so you can tell a real update from a stuck banner.',
    ],
  },
  {
    version: '1.8.3',
    versionCode: 21,
    date: '2026-09-09',
    changes: [
      'Scanning read only half the draft. The frame was often captured before the panel had got out of the way, so the panel itself covered the enemy picks — it now waits for a frame taken after the overlay is hidden.',
      'What the scan found now shows immediately, instead of staying hidden until you had picked the map by hand.',
      'The panel says how many brawlers it read, so a scan that worked no longer looks like one that did nothing.',
    ],
  },
  {
    version: '1.8.2',
    versionCode: 20,
    date: '2026-09-09',
    changes: [
      'Scan works again. It could get stuck on “Loading portraits…” with the button disabled for the rest of the session, and never recover.',
      'Tapping Scan before the portraits have finished downloading now waits and then scans, instead of doing nothing.',
    ],
  },
  {
    version: '1.8.1',
    versionCode: 19,
    date: '2026-09-08',
    changes: [
      'Fixes 1.8, which crashed on launch and could not start the bubble at all. If you installed it, download again — this installs over the top.',
    ],
  },
  {
    version: '1.8',
    versionCode: 18,
    date: '2026-09-08',
    changes: [
      'Scan the draft instead of typing it: one tap reads the bans and picks off your screen and fills the board.',
      'The map is remembered. Confirm it once and every later scan on that map fills it in for you.',
      'Anything it is not sure about is left blank rather than guessed at — and correcting it teaches it that brawler for next time.',
    ],
  },
  {
    version: '1.7',
    versionCode: 17,
    date: '2026-09-08',
    changes: [
      'The keyboard no longer buries the draft picker: the panel moves above it, and searching is opt-in so the shortlist of likely picks is visible first.',
      'In landscape the keyboard no longer takes over the whole screen.',
    ],
  },
  {
    version: '1.6',
    versionCode: 16,
    date: '2026-09-04',
    changes: [
      'The panel says when it cannot reach the site, with a tap to retry, instead of spinning forever on a dropped connection.',
    ],
  },
  {
    version: '1.5',
    versionCode: 15,
    date: '2026-09-04',
    changes: [
      'The update notice downloads the new version directly, instead of sending you to the site to find the button.',
      'Links in the panel now open in your browser rather than inside the overlay.',
    ],
  },
  {
    version: '1.4',
    versionCode: 14,
    date: '2026-09-04',
    changes: [
      'The panel now tells you when a newer version of the app is out, and what changed in it.',
    ],
  },
  {
    version: '1.3',
    versionCode: 13,
    date: '2026-09-03',
    changes: [
      'Fixed the panel in landscape, which is how the game is actually played — it was arriving a third of its intended height.',
      'The bubble and panel now follow the screen when you rotate, instead of keeping coordinates from the previous orientation.',
      'The panel no longer lands on top of the bubble in landscape, which had been swallowing every tap meant for it.',
      'Filter the tier list by game mode, and the choice is remembered next time you open it.',
      'Tap any brawler for the star power, gadget and gears its owners run.',
    ],
  },
  {
    version: '1.2',
    versionCode: 12,
    date: '2026-09-03',
    changes: [
      'The panel opens on the Ranked tier list, built for the overlay, instead of loading the full site into a small window.',
    ],
  },
  {
    version: '1.1',
    versionCode: 11,
    date: '2026-09-03',
    changes: [
      'Rebuilt the app screen: real spacing, the site’s palette, and system bars that match.',
    ],
  },
  {
    version: '1.0',
    versionCode: 10,
    date: '2026-09-03',
    changes: [
      'First release. Tapping the bubble opens and closes the panel, dragging moves it, and dropping it on the target at the bottom closes it.',
    ],
  },
];

/** Releases newer than the version a reader is running. */
export function releasesSince(versionCode: number): BubbleRelease[] {
  return BUBBLE_CHANGELOG.filter((r) => r.versionCode > versionCode);
}

/**
 * The Google Play closed test (2026-10).
 *
 * A new personal developer account may only publish after 12 or more testers
 * have stayed opted in for 14 days in a row, so the first release goes to a
 * closed test fed by a Google Group anyone can join. `/bubble/test` walks a
 * player through the three steps, and the panel invites site-build users to
 * it while `open` is true.
 *
 * `open` stays false until Google has approved the test release: before that
 * the opt-in link answers with an error, and a page sending people into an
 * error is worse than no page. Flip it, push, and both appear.
 */
/**
 * The Bubble is public on Google Play (prepared 2026-10-28, off until Google
 * approves the production release; the review has no fixed length).
 *
 * The one switch for launch day: true ends the closed test everywhere
 * (`PLAY_TEST.open` follows it), points every Google Play badge straight at
 * the listing, turns the home page's tester card into a launch card,
 * redirects /bubble/test to /bubble. Since 2026-11-26 it is the only way to
 * get the app.
 */
export const PLAY_LIVE = true;

export const PLAY_TEST = {
  open: !PLAY_LIVE,
  /** Joining the group is what lets a Google account into the test. */
  groupUrl: 'https://groups.google.com/g/brawlzone-bubble-testers',
  /** Play's opt-in page for the closed test. */
  optInUrl: 'https://play.google.com/apps/testing/net.brawlzone.bubble',
  /** The listing; testers install from here once opted in. */
  listingUrl: 'https://play.google.com/store/apps/details?id=net.brawlzone.bubble',
  testersNeeded: 12,
  days: 14,
};
