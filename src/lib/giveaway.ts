/**
 * BrawlZone giveaways: rules as code, no server state.
 *
 * The first (gw1, 2026-10-27 to 11-30) was one €10 gift card. The second
 * (gw2, 2026-12-03, the owner's idea): eight Whale Watch Nita skins from the
 * owner's Supercell Creators vouchers, two drawn every week until New Year.
 * Entries carry over from draw to draw; a winner leaves the later draws.
 *
 * A raffle: points for entering (1), for confirming in the
 * Discord server (+2), for following on Instagram and TikTok and
 * subscribing on YouTube (+1 each, on the entrant's word: no platform lets
 * anyone check) and for every friend who enters with your link (+1, no
 * limit). Each point is a ticket: winners are drawn at random, weighted by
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
 * link works once): they live in ~/.brawlzone-vouchers.json on the server and
 * go to each winner by email.
 *
 * This file has no server imports: the form uses it too.
 */
export interface Giveaway {
  id: string;
  /** Shown as is; translations key off it. */
  prize: string;
  opensAt: string;
  closesAt: string;
  /** When winners are drawn, in order; the last is the close. */
  draws: string[];
  winnersPerDraw: number;
}

export const GIVEAWAY: Giveaway = {
  id: 'gw2',
  prize: 'Whale Watch Nita',
  // Opens with the deploy of 2026-12-03; two skins every Thursday night (UTC) until New Year.
  opensAt: '2026-12-03T16:00:00Z',
  closesAt: '2026-12-31T20:00:00Z',
  draws: ['2026-12-10T20:00:00Z', '2026-12-17T20:00:00Z', '2026-12-24T20:00:00Z', '2026-12-31T20:00:00Z'],
  winnersPerDraw: 2,
};

/** Skins to give away in all. */
export const PRIZE_COUNT = GIVEAWAY.draws.length * GIVEAWAY.winnersPerDraw;

/** The skin, from the Supercell Fan Kit (198x300). */
export const PRIZE_ART = '/fankit/skin/16000008-whalewatch-7f9c9721.webp';

/** The next draw still to come, or null once the last has passed. */
export function nextDraw(now = Date.now(), g = GIVEAWAY): string | null {
  return g.draws.find((d) => Date.parse(d) > now) ?? null;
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

export const FOLLOW_PLATFORMS = ['youtube', 'tiktok', 'instagram'] as const;
export type FollowPlatform = (typeof FOLLOW_PLATFORMS)[number];

export interface EntryCounts {
  base: 1;
  discord: number;
  follows: number;
  referrals: number;
  total: number;
}

export function entriesFor(discordConfirmed: boolean, referralCount: number, follows = 0): EntryCounts {
  const discord = discordConfirmed ? DISCORD_BONUS : 0;
  const referrals = Math.max(0, referralCount);
  const followed = Math.min(FOLLOW_PLATFORMS.length, Math.max(0, follows));
  return { base: 1, discord, follows: followed, referrals, total: 1 + discord + followed + referrals };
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
