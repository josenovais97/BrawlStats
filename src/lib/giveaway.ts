/**
 * BrawlZone giveaways: rules as code, no server state.
 *
 * The first (gw1, 2026-10-27 to 11-30) was one €10 gift card. The second
 * (gw2, 2026-12-03, the owner's idea): eight Whale Watch Nita skins from the
 * owner's Supercell Creators vouchers, two drawn every week until New Year.
 * Since 2026-12-10 the same entry is also in for thirteen Tabby Kit skins
 * (owner: "make another giveaway with those as well"; one entry for both),
 * drawn on Sundays to January 17. Entries carry over from draw to draw. A
 * winner leaves the later draws of that skin and stays in for the other.
 * Since 2026-12-16 five more prizes, each five Super Rare Starr Drops (the
 * owner's vouchers again), one winner a day on the days between the skins:
 * a draw every day of Christmas week.
 *
 * A raffle: points for entering (1), for confirming in the
 * Discord server (+2), for following on Instagram, TikTok, Telegram and
 * WhatsApp and subscribing on YouTube (+1 each, on the entrant's word: no
 * platform lets anyone check), for every friend who enters with your link
 * (+1, no limit) and for every day you finish a daily challenge puzzle (+1 a
 * day). Never for a Google Play review or install (asked 2026-12-10): Play's
 * "User Ratings, Reviews, and Installs" policy bans rewarding them, and the
 * price is the app. Each point is a ticket: winners are drawn at random, weighted by
 * points, from a public randomness beacon (drand) at the first round after
 * each draw time, so nobody -- us included -- could know them while entries
 * were open; lib/giveaway-draw and scripts/giveaway-draw.ts. The owner chose a
 * raffle over a most-points contest knowing a chance prize in Portugal can
 * need a council's authorisation.
 *
 * The YouTube point is the owner's call (2026-10-27), made after being told
 * YouTube treats a rewarded subscription as fake engagement and that the
 * Creator Code application could suffer for it.
 *
 * The voucher links themselves never touch the repo (it is public, and each
 * link works once): they live in ~/.brawlzone-vouchers*.json on the server and
 * go to each winner by email.
 *
 * This file has no server imports: the form uses it too.
 */
export interface Prize {
  /** The skin's name in the game, the same in every language; the Starr Drops' is translated with `t`. */
  name: string;
  /** A skin, or something else: the headline and the share text only promise skins. */
  skin: boolean;
  /** From the Supercell Fan Kit. */
  art: string;
  width: number;
  height: number;
  /** When the owner's voucher links stop working (Supercell Creators page). */
  validUntil: string;
}

/*
 * deploy/bin/brawlzone-giveaway-draw reads PRIZES and GIVEAWAY.draws from this
 * file's text: one prize and one draw a line, in this shape.
 */
export const PRIZES = {
  nita: { name: 'Whale Watch Nita', skin: true, art: '/fankit/skin/16000008-whalewatch-7f9c9721.webp', width: 198, height: 300, validUntil: '2027-02-03T16:18:00Z' },
  kit: { name: 'Tabby Kit', skin: true, art: '/fankit/skin/16000076-tabby-3100ca17.webp', width: 200, height: 268, validUntil: '2027-02-09T17:14:00Z' },
  drops: { name: '5 Super Rare Starr Drops', skin: false, art: '/giveaway/starr-drop.webp', width: 251, height: 300, validUntil: '2027-02-09T17:14:00Z' },
} satisfies Record<string, Prize>;
export type PrizeKey = keyof typeof PRIZES;

export interface DrawPlan {
  at: string;
  prize: PrizeKey;
  winners: number;
}

export interface Giveaway {
  id: string;
  opensAt: string;
  closesAt: string;
  /** When winners are drawn, in order; the last is the close. A draw's number is its place here: only ever add after the ones already drawn. */
  draws: DrawPlan[];
}

export const GIVEAWAY: Giveaway = {
  id: 'gw2',
  // Opens with the deploy of 2026-12-03: Nita on Thursdays until New Year, and
  // Kit on Sundays from 2026-12-10 (15 vouchers, two given away before). The
  // Starr Drops fill the days between from December 20 to 27.
  opensAt: '2026-12-03T16:00:00Z',
  closesAt: '2027-01-17T20:00:00Z',
  draws: [
    { at: '2026-12-10T20:00:00Z', prize: 'nita', winners: 2 },
    { at: '2026-12-13T20:00:00Z', prize: 'kit', winners: 2 },
    { at: '2026-12-17T20:00:00Z', prize: 'nita', winners: 2 },
    { at: '2026-12-20T20:00:00Z', prize: 'kit', winners: 2 },
    { at: '2026-12-21T20:00:00Z', prize: 'drops', winners: 1 },
    { at: '2026-12-22T20:00:00Z', prize: 'drops', winners: 1 },
    { at: '2026-12-23T20:00:00Z', prize: 'drops', winners: 1 },
    { at: '2026-12-24T20:00:00Z', prize: 'nita', winners: 2 },
    { at: '2026-12-25T20:00:00Z', prize: 'drops', winners: 1 },
    { at: '2026-12-26T20:00:00Z', prize: 'drops', winners: 1 },
    { at: '2026-12-27T20:00:00Z', prize: 'kit', winners: 2 },
    { at: '2026-12-31T20:00:00Z', prize: 'nita', winners: 2 },
    { at: '2027-01-03T20:00:00Z', prize: 'kit', winners: 2 },
    { at: '2027-01-10T20:00:00Z', prize: 'kit', winners: 2 },
    { at: '2027-01-17T20:00:00Z', prize: 'kit', winners: 3 },
  ],
};

/** The draws still to come. */
export function drawsLeft(now = Date.now(), g = GIVEAWAY): DrawPlan[] {
  return g.draws.filter((d) => Date.parse(d.at) > now);
}

/** The next draw still to come, or null once the last has passed. */
export function nextDraw(now = Date.now(), g = GIVEAWAY): DrawPlan | null {
  return drawsLeft(now, g)[0] ?? null;
}

/**
 * A draw every day of Christmas week (2026-12-16): the strip and the page say
 * so until the last of them.
 */
export const DAILY_RUN = { from: '2026-12-20T20:00:00Z', to: '2026-12-27T20:00:00Z' };
export const dailyRunAhead = (now = Date.now()): boolean => now < Date.parse(DAILY_RUN.to);

export const prizeCount = (draws: DrawPlan[]): number => draws.reduce((n, d) => n + d.winners, 0);

/** Prizes to give away in all. */
export const PRIZE_COUNT = prizeCount(GIVEAWAY.draws);

export interface PrizePlan extends Prize {
  key: PrizeKey;
  draws: DrawPlan[];
  count: number;
}

/** The prizes in `draws`, the one drawn first first, each with its own draws. */
export function prizesIn(draws: DrawPlan[]): PrizePlan[] {
  return [...new Set(draws.map((d) => d.prize))].map((key) => {
    const own = draws.filter((d) => d.prize === key);
    return { key, ...PRIZES[key], draws: own, count: prizeCount(own) };
  });
}

/** The prizes still to win; after the last draw, all of them. */
export function prizesLeft(now = Date.now(), g = GIVEAWAY): PrizePlan[] {
  const left = drawsLeft(now, g);
  return prizesIn(left.length ? left : g.draws);
}

/** "Tabby Kit + Whale Watch Nita": names only, so it reads in any language; `t` for the prizes that are not a skin. */
export const prizeNames = (prizes: { name: string }[], t: (text: string) => string = (text) => text): string => prizes.map((p) => t(p.name)).join(' + ');

/** Only the skins of `prizes`. */
export const skinsOf = <T extends Prize>(prizes: T[]): T[] => prizes.filter((p) => p.skin);

/**
 * Players with nothing left to win, for the points list: they have already
 * won every prize still to be drawn.
 */
export function doneWinning(drawn: { draw: number; winners: { tag: string | null }[] }[], now = Date.now(), g = GIVEAWAY): Set<string> {
  const left = new Set(drawsLeft(now, g).map((d) => d.prize));
  const won = new Map<string, Set<PrizeKey>>();
  for (const d of drawn) {
    const prize = g.draws[d.draw - 1]?.prize;
    if (!prize) continue;
    for (const { tag } of d.winners) if (tag) won.set(tag, (won.get(tag) ?? new Set()).add(prize));
  }
  return new Set([...won].filter(([, skins]) => [...left].every((p) => skins.has(p))).map(([tag]) => tag));
}

/**
 * The first giveaway's art (gw1, the Brawl Pass), kept for its result page:
 * the Fan Kit's ticket from its CDN, with our own box as the fallback.
 */
export const BRAWL_PASS_ART = 'https://media.ffycdn.net/eu/supercell/SV13DysQgucrc6QejnYd.png?width=600';
export const PRIZE_FALLBACK_ART = '/rewards/box-rainbow.png';

/**
 * Giveaways that are over, newest first, for "Earlier giveaways" on the page
 * and in the app (2026-12-09, owner: "show last giveaway and previous
 * winners"). Names only, as the draw replay already showed them; never a tag
 * (this repo is public).
 */
export const PAST_GIVEAWAYS: { id: string; prize: string; endedAt: string; winners: string[]; video: string | null }[] = [
  {
    id: 'gw1',
    prize: 'Brawl Pass',
    endedAt: '2026-11-30T20:00:00Z',
    winners: ['なずな'],
    video: 'https://brawlzone.net/social/viral/gwdraw-bdcd98299cc1db4a/video.mp4',
  },
];

/** Whether the page and the form are public (launched 2026-10-27). */
export const GIVEAWAY_PUBLIC = true;

/** Where the browser keeps the entrant's code (the name is the first giveaway's; an old code just finds no entry). */
export const CODE_KEY = 'bz-giveaway-gw1';

export const DISCORD_BONUS = 2;
/** Entries from one network in a day, so one phone cannot mint "friends". */
export const ENTRIES_PER_IP_PER_DAY = 3;

export function isOpen(now = Date.now(), g = GIVEAWAY): boolean {
  return now >= Date.parse(g.opensAt) && now < Date.parse(g.closesAt);
}

export function notOpenYet(now = Date.now(), g = GIVEAWAY): boolean {
  return now < Date.parse(g.opensAt);
}

export function hasClosed(now = Date.now(), g = GIVEAWAY): boolean {
  return now >= Date.parse(g.closesAt);
}

/** Telegram and WhatsApp since 2026-12-10 (owner: "Joining telegram group?"). */
export const FOLLOW_PLATFORMS = ['youtube', 'tiktok', 'instagram', 'telegram', 'whatsapp'] as const;
export type FollowPlatform = (typeof FOLLOW_PLATFORMS)[number];

/** An entry's follow columns, as the table has them. */
export interface FollowColumns {
  followedYoutube: boolean;
  followedTiktok: boolean;
  followedInstagram: boolean;
  followedTelegram: boolean;
  followedWhatsapp: boolean;
}

export const followCount = (e: FollowColumns): number =>
  Number(e.followedYoutube) + Number(e.followedTiktok) + Number(e.followedInstagram) + Number(e.followedTelegram) + Number(e.followedWhatsapp);

export interface EntryCounts {
  base: 1;
  discord: number;
  follows: number;
  referrals: number;
  /** Days with a finished daily challenge puzzle. */
  daily: number;
  total: number;
}

export function entriesFor(discordConfirmed: boolean, referralCount: number, follows = 0, dailyDays = 0): EntryCounts {
  const discord = discordConfirmed ? DISCORD_BONUS : 0;
  const referrals = Math.max(0, referralCount);
  const followed = Math.min(FOLLOW_PLATFORMS.length, Math.max(0, follows));
  const daily = Math.max(0, dailyDays);
  return { base: 1, discord, follows: followed, referrals, daily, total: 1 + discord + followed + referrals + daily };
}

export interface Standing {
  code: string;
  playerName: string;
  points: number;
  enteredAt: number;
}

/** Most points first; a tie goes to whoever entered first. */
export function rank<T extends Standing>(rows: T[]): T[] {
  return [...rows].sort((a, b) => b.points - a.points || a.enteredAt - b.enteredAt || a.code.localeCompare(b.code));
}

/** Eight characters a kid can read out over voice chat: no 0/O, 1/I/L. */
const CODE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
export function newCode(random: (n: number) => number): string {
  let out = '';
  for (let i = 0; i < 8; i++) out += CODE_ALPHABET[random(CODE_ALPHABET.length)];
  return out;
}

export function isCode(value: string | null | undefined): value is string {
  return !!value && /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}$/.test(value);
}

export function normaliseEmail(raw: string): string | null {
  const email = raw.trim().toLowerCase();
  return email.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email) ? email : null;
}
