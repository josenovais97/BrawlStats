import { ImageResponse } from 'next/og';

import { brawlerIconUrl, playerIconUrl } from '@/lib/brawlapi';
import { getBrawlerArtMap } from '@/lib/brawler-catalog';
import { frameDataUri, frameHole, LEVEL_TIERS, levelInk, type BrawlerLevel } from '@/lib/brawler-levels';
import { playerLevels } from '@/lib/brawler-levels-data';
import { getPlayer } from '@/lib/bs-api';
import { drawableName } from '@/lib/drawable-name';
import { nameColorToCss, titleCaseLabel } from '@/lib/format';
import { isIntlLocale, NUMBER_LOCALE, type Locale } from '@/lib/i18n';
import { BG, BODY, BRAND, DIM, DISPLAY, FG, loadIcon, MUTED, SLIDE_SIZE, slideFonts } from '@/lib/slide-chrome';
import { translate } from '@/lib/t';
import { displayTag, normalizeTag } from '@/lib/tags';
import type { BABrawler } from '@/types/brawlapi';

/** Frames under the three big ones. */
const REST = 8;

/**
 * A player's brawler levels as a phone story (2026-12-16), for the share
 * button of the profile's section: the total, the three best in big frames,
 * the next eight under them, and brawlzone.net at the foot. 404 without a
 * brawler won with in Ranked.
 */
export async function levelsStory(tag: string, lang: string): Promise<Response> {
  let player;
  try {
    player = await getPlayer(tag);
  } catch {
    return new Response('Not found', { status: 404 });
  }
  const levels = await playerLevels(normalizeTag(player.tag), player.tag).catch(() => []);
  if (levels.length === 0) return new Response('No Ranked wins', { status: 404 });
  const art = await getBrawlerArtMap().catch(() => new Map<number, BABrawler>());
  return levelsPicture({
    name: drawableName(player.name, displayTag(player.tag)),
    tag: displayTag(player.tag),
    color: nameColorToCss(player.nameColor),
    icon: playerIconUrl(player.icon?.id),
    levels,
    all: Math.max(art.size, levels.length),
    brawler: (id) => ({ name: titleCaseLabel(art.get(id)?.name ?? ''), icon: brawlerIconUrl(id) }),
    locale: isIntlLocale(lang) ? lang : 'en',
  });
}

export async function levelsPicture({
  name,
  tag,
  color,
  icon,
  levels,
  all,
  brawler,
  locale,
}: {
  name: string;
  tag: string;
  color: string;
  icon: string;
  levels: BrawlerLevel[];
  all: number;
  brawler: (id: number) => { name: string; icon: string };
  locale: Locale;
}): Promise<Response> {
  const t = (text: string, vars?: Record<string, string | number>) => translate(locale, text, vars);
  const number = (n: number) => n.toLocaleString(NUMBER_LOCALE[locale]);
  const top = levels.slice(0, 3);
  const rest = levels.slice(3, 3 + REST);
  const [fonts, face, ...faces] = await Promise.all([
    slideFonts(),
    loadIcon(icon, 200),
    ...[...top, ...rest].map((l) => loadIcon(brawler(l.brawlerId).icon, 260)),
  ]);
  const pictures = new Map([...top, ...rest].map((l, i) => [l.brawlerId, faces[i]]));
  const best = levels[0].tier;

  const frame = (l: BrawlerLevel, size: number, font: number) => {
    const hole = frameHole(l.tier);
    const picture = pictures.get(l.brawlerId);
    return (
      <div key={l.brawlerId} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', width: size }}>
        <div style={{ position: 'relative', display: 'flex', width: size, height: Math.round(size * 1.13) }}>
          {picture ? (
            // eslint-disable-next-line @next/next/no-img-element -- Satori draws a plain <img>
            <img
              src={picture}
              alt=""
              width={Math.round(hole.size * size)}
              height={Math.round(hole.size * size)}
              style={{ position: 'absolute', left: hole.left * size, top: hole.top * size, borderRadius: hole.radius * size, background: '#1b2136' }}
            />
          ) : null}
          {/* eslint-disable-next-line @next/next/no-img-element -- Satori draws a plain <img> */}
          <img src={frameDataUri(l.tier)} alt="" width={size} height={Math.round(size * 1.13)} style={{ position: 'absolute', left: 0, top: 0 }} />
          <div
            style={{
              position: 'absolute',
              left: 0,
              top: Math.round(size * 0.865),
              width: size,
              display: 'flex',
              justifyContent: 'center',
              fontFamily: DISPLAY,
              fontSize: Math.round(size * 0.185),
              lineHeight: 1,
              color: levelInk(l.tier),
            }}
          >
            {String(l.level)}
          </div>
        </div>
        <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: font, marginTop: 6 }}>{brawler(l.brawlerId).name}</div>
      </div>
    );
  };

  const png = new ImageResponse(
    (
      <div style={{ width: '100%', height: '100%', display: 'flex', flexDirection: 'column', padding: '110px 70px 290px 70px', background: BG, color: FG, fontFamily: BODY }}>
        <div
          style={{
            position: 'absolute',
            top: 0,
            left: 0,
            width: SLIDE_SIZE.width,
            height: SLIDE_SIZE.height,
            background: `linear-gradient(170deg, ${best.mid}66 0%, rgba(11,15,29,0) 46%, rgba(11,15,29,0) 72%, rgba(255,197,61,0.2) 100%)`,
          }}
        />
        <div style={{ position: 'absolute', top: 0, left: 0, width: SLIDE_SIZE.width, height: 10, background: BRAND }} />

        <div style={{ display: 'flex', alignItems: 'center', gap: 26 }}>
          {face ? (
            // eslint-disable-next-line @next/next/no-img-element -- Satori draws a plain <img>
            <img src={face} alt="" width={120} height={120} style={{ borderRadius: 24, background: '#1b2136' }} />
          ) : null}
          <div style={{ display: 'flex', flexDirection: 'column', flex: 1 }}>
            <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 62, color, lineHeight: 1.05 }}>{name}</div>
            <div style={{ display: 'flex', fontSize: 32, color: DIM }}>{tag}</div>
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'flex-end', justifyContent: 'space-between', marginTop: 34 }}>
          <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 84, lineHeight: 1, maxWidth: 620 }}>{t('Brawler levels')}</div>
          <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end' }}>
            <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 128, lineHeight: 0.9, color: BRAND }}>{number(levels.reduce((n, l) => n + l.level, 0))}</div>
            <div style={{ display: 'flex', fontSize: 32, color: MUTED }}>{t('Total level')}</div>
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'flex-end', justifyContent: 'center', gap: 24, marginTop: 36 }}>
          {[top[1], top[0], top[2]].filter((l): l is BrawlerLevel => Boolean(l)).map((l) => (l === top[0] ? frame(l, 380, 52) : frame(l, 256, 40)))}
        </div>

        <div style={{ display: 'flex', gap: 14, marginTop: 34 }}>
          {[...LEVEL_TIERS].reverse().map((tier) => (
            <div
              key={tier.id}
              style={{
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                flex: 1,
                padding: '10px 0 12px 0',
                borderRadius: 24,
                color: '#0a1030',
                background: `linear-gradient(135deg, ${tier.light}, ${tier.mid} 50%, ${tier.dark})`,
              }}
            >
              <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 58, lineHeight: 1 }}>{String(levels.filter((l) => l.tier.id === tier.id).length)}</div>
              <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 30 }}>{t(tier.label)}</div>
            </div>
          ))}
        </div>

        <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'center', gap: '20px 24px', marginTop: 34 }}>{rest.map((l) => frame(l, 190, 30))}</div>

        <div style={{ display: 'flex', flex: 1, minHeight: 20 }} />
        <div style={{ display: 'flex', alignItems: 'center', gap: 16 }}>
          <div style={{ display: 'flex', width: 10, height: 92, borderRadius: 5, background: BRAND }} />
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            <div style={{ display: 'flex', fontFamily: DISPLAY, fontSize: 52, color: BRAND }}>brawlzone.net</div>
            <div style={{ display: 'flex', fontSize: 32, color: DIM }}>{t('{n} of {all} brawlers', { n: levels.length, all })}</div>
          </div>
        </div>
      </div>
    ),
    { ...SLIDE_SIZE, fonts },
  );
  return new Response(await png.arrayBuffer(), { headers: { 'content-type': 'image/png', 'cache-control': 'private, max-age=300' } });
}
