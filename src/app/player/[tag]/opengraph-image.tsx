import { ImageResponse } from 'next/og';

import { getOfficialBrawlers, getPlayer } from '@/lib/bs-api';
import { playerIconUrl } from '@/lib/brawlapi';
import { loadIcon } from '@/lib/slide-chrome';
import { drawableName } from '@/lib/drawable-name';
import { nameColorToCss, titleCaseLabel } from '@/lib/format';
import { SITE_NAME } from '@/lib/site';
import { computeSkillScore } from '@/lib/skill-score';
import { displayTag } from '@/lib/tags';

/**
 * Share card for a player profile.
 *
 * A profile link is the most-shared thing on a site like this, and until now
 * it unfurled as bare text. Built with Satori, so this is flexbox and a subset
 * of CSS only — no grid, no custom utilities, no Tailwind.
 *
 * Skill Score leads, and that is the whole point of the layout.
 *
 * The card used to open with Trophies, Peak, Brawlers and 3v3 wins: four
 * figures the game itself already shows the player, that every competing site
 * also shows, and two of which are the same number for anyone currently at
 * their peak. Nothing in that row was a reason to click.
 *
 * Skill Score is the one thing here that exists nowhere else — it separates
 * how good a player is from how much has been poured into the account, which
 * is a claim people argue with. An argument travels; a trophy count does not.
 */

export const alt = 'Brawl Stars player profile';
export const size = { width: 1200, height: 630 };
export const contentType = 'image/png';

/*
 * Rendered per request, like the page. It used to be ISR (`revalidate` plus an
 * empty `generateStaticParams`), but the player comes from a live `no-store`
 * fetch, which a cached route may not make: the call threw, the catch below
 * served the plain BRAWLZONE fallback, and every shared profile link previewed
 * as that (found 2026-10-15). /player is behind the proxy's rate limit, and a
 * preview is fetched once per share, by the app unfurling it.
 */
export const dynamic = 'force-dynamic';

export default async function Image({ params }: { params: Promise<{ tag: string }> }) {
  const { tag } = await params;

  let player;
  try {
    player = await getPlayer(tag);
  } catch {
    // A card that says nothing beats a broken unfurl, and a 404 here would
    // leave the sharer with no preview at all.
    return fallback();
  }

  const accent = nameColorToCss(player.nameColor);
  const club = drawableName(player.club?.name ?? '', '');
  const number = (n: number) => n.toLocaleString('en-US');

  /*
   * The roster size scales completeness as Supercell adds brawlers, exactly as
   * the page does. Degrades rather than fails: without it the player's own
   * roster is treated as complete, which only makes the smurf check more
   * conservative — and a share card must never fail over a secondary call.
   */
  const catalogue = await getOfficialBrawlers()
    .then((res) => res.items.length)
    .catch(() => undefined);
  const skill = computeSkillScore(player, catalogue);
  // As PNG data: the Fan Kit icons are WebP paths on this domain, which the
  // card renderer can neither fetch nor decode.
  const icon = await loadIcon(playerIconUrl(player.icon?.id), 296);

  /*
   * Peak is dropped. It equals Trophies for anyone currently at their highest,
   * which is most active accounts, and a card showing one number twice wastes
   * a quarter of itself.
   */
  /*
   * Peak Ranked leads, when there is one.
   *
   * The card had trophies, brawlers and 3v3 wins -- three numbers that mostly
   * measure how long an account has existed. Ranked is the only mode where
   * matchmaking pairs comparable opponents, so it is the one line on here that
   * says the account is *good* rather than *old*, and it is what people quote
   * at each other. Omitted rather than shown empty for the many accounts that
   * have never played it: a blank row invites the reader to wonder what is
   * broken.
   *
   * The all-time peak rather than the current standing, because the season
   * resets everyone to the floor and a card shared in week one would otherwise
   * flatter nobody.
   */
  // titleCaseLabel, not the raw value: the API returns "MYTHIC I" and the card
  // was the only place on the site shouting it. lib/skill-score already
  // title-cases the same field for the page.
  const peakRankName = player.highestAllTimeRankedRankName ?? player.highestSeasonRankedRankName;
  const peakRank = peakRankName ? titleCaseLabel(peakRankName) : undefined;

  const stats: [string, string][] = [
    ...(peakRank ? ([['Peak Ranked', peakRank]] as [string, string][]) : []),
    ['Trophies', number(player.trophies)],
    ['Brawlers', String(player.brawlers.length)],
    ['3v3 wins', number(player['3vs3Victories'])],
  ];

  return new ImageResponse(
    (
      <div
        style={{
          width: '100%',
          height: '100%',
          display: 'flex',
          flexDirection: 'column',
          justifyContent: 'space-between',
          padding: 72,
          background: '#0b0f1d',
          color: '#f2f5ff',
          fontFamily: 'sans-serif',
        }}
      >
        {/* A wash in the player's own name colour, the same trick the page
            header uses, so the card feels like the profile it links to.
            A linear gradient rather than the page's radial one: Satori has no
            radial-gradient and no blur, and a plain circle left a hard edge
            cutting across the stat row. */}
        <div
          style={{
            position: 'absolute',
            top: 0,
            left: 0,
            width: 1200,
            height: 630,
            background: `linear-gradient(125deg, ${accent} 0%, transparent 60%)`,
            opacity: 0.2,
          }}
        />

        <div style={{ display: 'flex', alignItems: 'center', gap: 32 }}>
          {icon ? (
            <img src={icon} alt="" width={148} height={148} style={{ borderRadius: 28, background: '#1b2136' }} />
          ) : (
            <div style={{ display: 'flex', width: 148, height: 148, borderRadius: 28, background: '#1b2136' }} />
          )}
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            <div
              style={{
                fontSize: 76,
                fontWeight: 900,
                letterSpacing: -1,
                color: accent,
                lineHeight: 1.05,
              }}
            >
              {drawableName(player.name, displayTag(player.tag))}
            </div>
            {/* One interpolation, not two: Satori requires an explicit display
                on any element with more than one child node, and two adjacent
                expressions count as two. */}
            <div style={{ fontSize: 32, color: '#8b95b8', marginTop: 8 }}>
              {`${displayTag(player.tag)}${club ? `  ·  ${club}` : ''}`}
            </div>
          </div>
        </div>

        <div style={{ display: 'flex', gap: 20, alignItems: 'stretch' }}>
          {/* The hero. Gold border and the brand colour, so the eye lands here
              before it reaches the figures the game already gave the player. */}
          <div
            style={{
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'center',
              width: 430,
              padding: '22px 32px',
              borderRadius: 20,
              background: '#151a2e',
              border: '2px solid #ffc53d',
            }}
          >
            <div style={{ fontSize: 24, color: '#ffc53d', letterSpacing: 1 }}>SKILL SCORE</div>
            {/* One text node: Satori wants an explicit display on anything with
                more than one child, and adjacent expressions count as two. */}
            <div style={{ fontSize: 82, fontWeight: 900, marginTop: 2, lineHeight: 1.05 }}>
              {`${skill.score.toFixed(1)} / 10`}
            </div>
            <div style={{ fontSize: 30, color: '#f2f5ff', marginTop: 4 }}>
              {skill.flag ? `${skill.tier}  ·  ${skill.flag.label}` : skill.tier}
            </div>
          </div>

          <div style={{ display: 'flex', flexDirection: 'column', flex: 1, gap: 12 }}>
            {stats.map(([label, value]) => (
              <div
                key={label}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  flex: 1,
                  padding: '0 28px',
                  borderRadius: 16,
                  background: '#151a2e',
                  border: '1px solid #242b45',
                }}
              >
                <div style={{ fontSize: 26, color: '#8b95b8' }}>{label}</div>
                <div style={{ fontSize: 40, fontWeight: 900 }}>{value}</div>
              </div>
            ))}
          </div>
        </div>

        <div
          style={{
            display: 'flex',
            fontSize: 28,
            fontWeight: 700,
            color: '#ffc53d',
            letterSpacing: 2,
          }}
        >
          {SITE_NAME.toUpperCase()}
        </div>
      </div>
    ),
    size,
  );
}

function fallback() {
  return new ImageResponse(
    (
      <div
        style={{
          width: '100%',
          height: '100%',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          background: '#0b0f1d',
          color: '#ffc53d',
          fontSize: 64,
          fontWeight: 900,
          letterSpacing: 4,
          fontFamily: 'sans-serif',
        }}
      >
        {SITE_NAME.toUpperCase()}
      </div>
    ),
    size,
  );
}
