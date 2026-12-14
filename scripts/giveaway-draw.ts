/**
 * One draw of the skins giveaway (see lib/giveaway, lib/giveaway-draw).
 *
 *   docker compose run --rm -T sampler node --import tsx --conditions=react-server scripts/giveaway-draw.ts \
 *     --draw N [--won TAG ...] [--rehearsal] [removed-tag ...]
 *
 * Draw N (1-based, GIVEAWAY.draws) uses every entry made before its time and
 * the first drand round published at or after it, so the randomness did not
 * exist while anyone could still enter. It picks that draw's number of
 * winners, each over the list without the ones before (drawWinners).
 *
 * --won: earlier winners of the same skin, out of this draw (the friends they
 * brought still count). Positional tags: players removed for breaking the rules, with the
 * points they brought. deploy/bin/brawlzone-giveaway-draw passes both, runs
 * this, keeps the recording and does everything after.
 *
 * Prints, one JSON line each:
 *   WINNERS  tag, name, email and tickets of each winner: private, for the emails
 *   VIDEO    the replay's data (make.py gwdraw): names and tickets in draw order, no emails, no codes
 *   PROOF    everything needed to redo the draw, tags included: private
 *   PUBLIC   what goes on brawlzone.net: the list as tags and points, the round, each pick
 * Privacy-excluded players (lib/opted-out) are drawn like anyone else but never named.
 *
 * Bubble Supporters who did not enter are in with one ticket each (2026-12-14,
 * lib/giveaway-draw supporterEntries): the apps kept for games in the last 45
 * days and the Supporter badges, both from before the draw time, and only
 * purchases Google confirmed as paid or promo (lib/play-purchase; badges from
 * before 2026-12-15 count as confirmed: the three known then were real). They have no
 * email, so WINNERS marks them `supporter` and the wrapper leaves the skin
 * for their app (giveaway_prizes) instead of mailing it.
 *
 * --rehearsal runs it all on the newest randomness already out, before the
 * draw time, and names nobody. --test does the same but prints everything,
 * for the wrapper's dress rehearsal (emails to the owner, video not posted).
 */
import { GIVEAWAY, PRIZES, entriesFor } from '@/lib/giveaway';
import { drawWinners, supporterEntries, ticketsFor } from '@/lib/giveaway-draw';
import { GOOD_STATES } from '@/lib/play-purchase';

/** Badges from before Google checked purchases (2026-12-14: all three known, none fake) count as checked. */
const CHECKED_FROM = new Date('2026-12-15T00:00:00Z');
import { isOptedOut } from '@/lib/opted-out';
import { getPrisma } from '@/lib/prisma';

const DRAND = 'https://api.drand.sh';

function args() {
  const a = process.argv.slice(2);
  let draw = 0;
  let rehearsal = false;
  let test = false;
  const won = new Set<string>();
  const removed = new Set<string>();
  const tag = (t: string) => `#${t.replace(/^#/, '').toUpperCase()}`;
  for (let i = 0; i < a.length; i++) {
    if (a[i] === '--draw') draw = Number(a[++i]);
    else if (a[i] === '--won') won.add(tag(a[++i] ?? ''));
    else if (a[i] === '--rehearsal') rehearsal = true;
    else if (a[i] === '--test') test = true;
    else removed.add(tag(a[i]));
  }
  if (!Number.isInteger(draw) || draw < 1 || draw > GIVEAWAY.draws.length) throw new Error(`--draw 1..${GIVEAWAY.draws.length}`);
  return { draw, rehearsal, test, won, removed };
}

/** "THU DEC 17", for the replay's last scene. */
function label(iso: string): string {
  const d = new Date(iso);
  return d.toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric', timeZone: 'UTC' }).replace(',', '').toUpperCase();
}

async function main(): Promise<void> {
  const { draw, rehearsal, test, won, removed } = args();
  const early = rehearsal || test;
  const { at: drawAt, prize: prizeKey, winners } = GIVEAWAY.draws[draw - 1];
  const prize = PRIZES[prizeKey].name;
  const at = Date.parse(drawAt);
  if (!early && Date.now() < at) throw new Error(`draw ${draw} is at ${drawAt}`);

  const prisma = getPrisma();
  if (!prisma) throw new Error('no DATABASE_URL');
  const cutoff = early ? Math.min(at, Date.now()) : at;
  const entered = await prisma.giveawayEntry.findMany({ where: { giveaway: GIVEAWAY.id, createdAt: { lt: new Date(cutoff) } } });
  const before = new Date(cutoff);
  const [keptAll, badgesAll, checked] = await Promise.all([
    prisma.keptPlayer.findMany({
      where: { createdAt: { lt: before }, seenAt: { gte: new Date(cutoff - 45 * 86_400_000) } },
      select: { tag: true, name: true, tokenHash: true, createdAt: true },
    }),
    prisma.bubbleSupporter.findMany({ where: { createdAt: { lt: before } }, select: { tag: true, tokenHash: true, createdAt: true } }),
    prisma.playPurchase.findMany({ where: { state: { in: [...GOOD_STATES] } }, select: { tokenHash: true } }),
  ]);
  // Only purchases Google confirmed (lib/play-purchase), or badges from before the check existed.
  const paid = new Set(checked.map((c) => c.tokenHash));
  const real = (r: { tokenHash: string; createdAt: Date }) => paid.has(r.tokenHash) || r.createdAt < CHECKED_FROM;
  const keptApps = keptAll.filter(real);
  const badges = badgesAll.filter(real);
  const autoTags = [...new Set([...keptApps.map((k) => k.tag), ...badges.map((b) => b.tag)])];
  const known = new Map((await prisma.playerName.findMany({ where: { tag: { in: autoTags } }, select: { tag: true, name: true } })).map((p) => [p.tag, p.name]));
  const keptName = new Map(keptApps.map((k) => [k.tag, k.name]));
  // A tag with no name anywhere is not a player the game knows (Google's review phone bought one on 2026-12-10).
  const auto = supporterEntries(
    autoTags.flatMap((tag) => {
      const name = keptName.get(tag) || known.get(tag);
      return name ? [{ tag, name }] : [];
    }),
    new Set(entered.map((r) => r.playerTag)),
  );
  const rows = [...entered.map((r) => ({ ...r, supporter: false as const })), ...auto];
  const tickets = ticketsFor(rows, removed, won, (d, r, f, days) => entriesFor(d, r, f, days).total);

  const info = (await (await fetch(`${DRAND}/info`)).json()) as { period: number; genesis_time: number };
  const from = early ? Math.min(at, Date.now() - 120_000) : at;
  const round = Math.ceil((from / 1000 - info.genesis_time) / info.period) + 1;
  const beacon = (await (await fetch(`${DRAND}/public/${round}`)).json()) as { round: number; randomness: string };
  if (beacon.round !== round || !/^[0-9a-f]{64}$/.test(beacon.randomness)) throw new Error('bad beacon reply');

  if (!tickets.length) {
    console.log(`NOENTRIES draw ${draw}: nobody to draw from`);
    return;
  }
  const picks = drawWinners(tickets, beacon.randomness, winners);
  const byCode = new Map(rows.map((r) => [r.code, r]));
  const hidden = (t: string) => isOptedOut(t);

  // The replay: every ticket in the order the first pick used; each later pick runs over the line without the winners before it.
  const order = [...tickets].sort((a, b) => a.code.localeCompare(b.code));
  const index = new Map(order.map((t, i) => [t.code, i]));
  const shown = (code: string) => {
    const r = byCode.get(code)!;
    return hidden(r.playerTag) ? { name: '', tag: null } : { name: r.playerName, tag: r.playerTag };
  };
  const next = GIVEAWAY.draws[draw];
  const video = {
    draw,
    draws: GIVEAWAY.draws.length,
    prize,
    next: next ? label(next.at) : null,
    nextPrize: next ? PRIZES[next.prize].name : null,
    entrants: order.length,
    line: order.map((t) => ({ n: shown(t.code).name, k: t.entries })),
    picks: picks.map((p) => ({ ticket: p.point + 1, tickets: p.total, idx: index.get(p.winner.code)!, winner: { ...shown(p.winner.code), tickets: p.winner.entries } })),
  };
  // The replay must land where the draw did.
  const out = new Set<number>();
  for (const p of video.picks) {
    const line = video.line.flatMap((e, i) => (out.has(i) ? [] : Array<number>(e.k).fill(i)));
    if (line.length !== p.tickets || line[p.ticket - 1] !== p.idx) throw new Error('the replay does not match the draw');
    out.add(p.idx);
  }

  if (rehearsal) {
    console.log(`REHEARSAL ok: draw ${draw}, entrants ${tickets.length} (${auto.length} Supporters in automatically), tickets ${picks[0].total}, ${picks.length} picked on round ${round} and the replay matches.`);
    return;
  }
  console.log(`entrants ${tickets.length}, tickets ${picks[0].total}, drand round ${round}`);
  console.log(
    'WINNERS ' +
      JSON.stringify(
        picks.map((p) => {
          const r = byCode.get(p.winner.code)!;
          return { tag: r.playerTag, name: r.playerName, email: r.email, supporter: r.supporter, tickets: p.winner.entries, hidden: hidden(r.playerTag) };
        }),
      ),
  );
  console.log('VIDEO ' + JSON.stringify(video));
  const list = order.map((t) => [t.playerTag, t.entries] as const);
  console.log(
    'PROOF ' +
      JSON.stringify({
        giveaway: GIVEAWAY.id,
        draw,
        drawAt,
        prize,
        drand: { chain: `${DRAND}/info`, round, randomness: beacon.randomness },
        removed: [...removed],
        won: [...won],
        picks: picks.map((p) => ({ digest: p.digest, point: p.point, total: p.total, winner: p.winner.playerTag })),
        list,
      }),
  );
  console.log(
    'PUBLIC ' +
      JSON.stringify({
        draw,
        drawAt,
        prize,
        round,
        randomness: beacon.randomness,
        winners: picks.map((p) => ({ ...shown(p.winner.code), ticket: p.point + 1, tickets: p.total, digest: p.digest })),
        list: list.map(([t, k]) => [hidden(t) ? 'hidden' : t, k]),
      }),
  );
}

main().then(
  () => process.exit(0),
  (err) => {
    console.error(err instanceof Error ? err.message : err);
    process.exit(1);
  },
);
