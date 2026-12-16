import Image from 'next/image';
import Link from 'next/link';

import { brawlerName } from '@/components/player/season/shared';
import { ShareImageButton } from '@/components/share-image-button';
import { Panel } from '@/components/ui/panel';
import { brawlerIconUrl } from '@/lib/brawlapi';
import { frameHole, frameMarkup, frameRing, LEVEL_TIERS, levelInk, type BrawlerLevel, type LevelTier } from '@/lib/brawler-levels';
import { playerLevels } from '@/lib/brawler-levels-data';
import { formatNumber } from '@/lib/format';
import { localePath } from '@/lib/i18n';
import { requestLocale } from '@/lib/request-locale';
import { brawlerPath } from '@/lib/slugs';
import { getT } from '@/lib/t';
import type { BABrawler } from '@/types/brawlapi';
import type { BSPlayer } from '@/types/brawlstars';

/** Frames shown before "Show all". */
const FIRST = 8;

/**
 * Brawler levels on the profile (2026-12-16): every brawler won with in
 * Ranked, in the frame its level has in the Bubble app, the three best on
 * top, and a picture of them to share. A Supporter's frames shine here too.
 */
export async function PlayerLevels({
  player,
  tag,
  brawlerMeta,
  shining,
}: {
  player: BSPlayer;
  tag: string;
  brawlerMeta: Map<number, BABrawler>;
  shining: boolean;
}) {
  const levels = await playerLevels(tag, player.tag).catch(() => []);
  return <LevelsPanel levels={levels} tag={tag} brawlerMeta={brawlerMeta} shining={shining} />;
}

export function LevelsPanel({
  levels,
  tag,
  brawlerMeta,
  shining,
}: {
  levels: BrawlerLevel[];
  tag: string;
  brawlerMeta: Map<number, BABrawler>;
  shining: boolean;
}) {
  if (levels.length === 0) return null;
  const locale = requestLocale();
  const t = getT(locale);
  const top = levels.slice(0, 3);
  const best = levels[0].tier;
  const href = (id: number) => localePath(locale, brawlerPath(id, brawlerMeta.get(id)?.name));
  const cell = (l: BrawlerLevel) => (
    <li key={l.brawlerId}>
      <Link href={href(l.brawlerId)} prefetch={false} className="group block text-center">
        <Frame level={l} src={brawlerIconUrl(l.brawlerId)} shining={shining} className="w-full transition-transform group-hover:-translate-y-0.5" />
        <span className="label-game mt-1 block truncate text-xs sm:text-sm">{brawlerName(l.brawlerId, brawlerMeta)}</span>
        <span className="mt-1 block h-1.5 overflow-hidden rounded-full bg-surface-3">
          <span className="block h-full rounded-full" style={{ width: `${Math.max(6, l.share * 100)}%`, background: l.tier.mid }} />
        </span>
        <span className="mt-0.5 block text-[11px] tabular-nums text-muted">
          {formatNumber(l.wins)}/{formatNumber(l.next)}
        </span>
      </Link>
    </li>
  );
  const grid = 'grid grid-cols-4 gap-x-3 gap-y-4 md:grid-cols-8';

  return (
    <Panel title={t('Brawler levels')} id="levels">
      <FrameDefs shining={shining} />
      <div
        className="relative isolate flex flex-col items-center gap-5 overflow-hidden rounded-2xl border-2 border-ink px-4 py-5 sm:flex-row sm:justify-between sm:gap-8 sm:px-7"
        style={{ background: `linear-gradient(140deg, color-mix(in srgb, ${best.mid} 46%, #1b2a6b), color-mix(in srgb, ${best.mid} 12%, #111a44))` }}
      >
        <div className="flex w-full max-w-[19rem] items-end justify-center gap-[3%] sm:max-w-[25rem]">
          {[top[1], top[0], top[2]].filter((l): l is BrawlerLevel => Boolean(l)).map((l) => {
            const first = l === top[0];
            return (
              <Link key={l.brawlerId} href={href(l.brawlerId)} prefetch={false} className={`block text-center ${first ? 'w-[39%]' : 'w-[27.5%]'}`}>
                <Frame level={l} src={brawlerIconUrl(l.brawlerId)} shining={shining} className="w-full" />
                <span className={`label-game mt-1 block truncate ${first ? 'text-base' : 'text-sm'}`}>{brawlerName(l.brawlerId, brawlerMeta)}</span>
              </Link>
            );
          })}
        </div>
        <div className="flex w-full max-w-sm flex-col items-center gap-3 sm:items-end">
          <div className="text-center sm:text-right">
            <p className="display text-game-stroke text-5xl leading-none text-brand tabular-nums">{formatNumber(levels.reduce((n, l) => n + l.level, 0))}</p>
            <p className="mt-1 text-sm text-foreground/85">
              {t('Total level')} · {t('{n} of {all} brawlers', { n: levels.length, all: Math.max(brawlerMeta.size, levels.length) })}
            </p>
          </div>
          <ul className="grid w-full grid-cols-4 gap-1.5">
            {[...LEVEL_TIERS].reverse().map((tier) => {
              const n = levels.filter((l) => l.tier.id === tier.id).length;
              return (
                <li
                  key={tier.id}
                  className="rounded-xl border-2 border-ink px-1 py-1 text-center"
                  style={{ background: `linear-gradient(135deg, ${tier.light}, ${tier.mid} 50%, ${tier.dark})`, color: '#0a1030', opacity: n === 0 ? 0.45 : 1 }}
                >
                  <span className="display block text-lg leading-none tabular-nums [text-shadow:none]">{n}</span>
                  <span className="label-game block truncate text-[11px] leading-tight">{t(tier.label)}</span>
                </li>
              );
            })}
          </ul>
          <ShareImageButton
            src={`/player/${encodeURIComponent(tag)}/levels-story`}
            fileName={`brawlzone-levels-${tag}.png`}
            kind="levels"
            label={t('Share these levels')}
          />
        </div>
      </div>
      <p className="mt-3 text-center text-sm text-muted">{t('Win Ranked games with a brawler to level it up. New frames at levels 5, 10 and 15.')}</p>
      <ul className={`mt-5 ${grid}`}>{levels.slice(0, FIRST).map(cell)}</ul>
      {levels.length > FIRST ? (
        <details className="group/all mt-4">
          <summary className="label-game mx-auto block w-fit cursor-pointer list-none text-sm text-brand hover:underline group-open/all:hidden [&::-webkit-details-marker]:hidden">
            {t('Show all {n}', { n: levels.length })}
          </summary>
          <ul className={grid}>{levels.slice(FIRST).map(cell)}</ul>
        </details>
      ) : null}
    </Panel>
  );
}

const symbol = (tier: LevelTier) => `lvl-${tier.id}`;

/** The four frames once; every brawler on the page points at its own. */
function FrameDefs({ shining }: { shining: boolean }) {
  return (
    <svg aria-hidden width="0" height="0" className="absolute">
      {shining ? (
        <defs>
          {/* White with a breath of colour on both sides; it crosses, then rests. */}
          <linearGradient id="lvl-foil" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="55" y2="33">
            <stop offset="0" stopColor="#fff" stopOpacity="0" />
            <stop offset=".22" stopColor="#ff8ae0" stopOpacity=".4" />
            <stop offset=".42" stopColor="#fff" />
            <stop offset=".58" stopColor="#fff" />
            <stop offset=".78" stopColor="#5ce1ff" stopOpacity=".4" />
            <stop offset="1" stopColor="#fff" stopOpacity="0" />
            <animateTransform attributeName="gradientTransform" type="translate" values="-75 0;160 0;160 0" keyTimes="0;.55;1" dur="3.4s" repeatCount="indefinite" />
          </linearGradient>
        </defs>
      ) : null}
      {LEVEL_TIERS.map((tier) => {
        const ring = frameRing(tier);
        return (
          <symbol key={tier.id} id={symbol(tier)} viewBox="0 0 100 113">
            <g dangerouslySetInnerHTML={{ __html: frameMarkup(tier, symbol(tier)) }} />
            {shining ? <path d={ring.d} fill="none" stroke="url(#lvl-foil)" strokeWidth={ring.width} className="motion-reduce:hidden" /> : null}
          </symbol>
        );
      })}
    </svg>
  );
}

/** A brawler in its level's frame: the picture, the metal over its edges, the number in the shield. */
function Frame({ level, src, shining, className }: { level: BrawlerLevel; src: string; shining: boolean; className: string }) {
  const hole = frameHole(level.tier);
  const high = 113 / 100;
  return (
    <span
      className={`relative block ${shining ? 'drop-shadow-[0_0_6px_rgb(255_255_255/0.25)]' : ''} ${className}`}
      style={{ aspectRatio: '100 / 113', containerType: 'inline-size' }}
    >
      <Image
        src={src}
        alt=""
        width={120}
        height={120}
        unoptimized
        className="absolute bg-surface-3 object-cover"
        style={{
          left: `${hole.left * 100}%`,
          top: `${(hole.top / high) * 100}%`,
          width: `${hole.size * 100}%`,
          height: `${(hole.size / high) * 100}%`,
          borderRadius: `${hole.radius * 100}cqw`,
        }}
      />
      <svg aria-hidden viewBox="0 0 100 113" className="absolute inset-0 size-full">
        <use href={`#${symbol(level.tier)}`} />
      </svg>
      <span
        className="display absolute inset-x-0 text-center leading-none tabular-nums"
        style={{ top: `${(88 / 113) * 100}%`, fontSize: '18cqw', color: levelInk(level.tier), textShadow: '0 1.2cqw 0 #050A1F' }}
      >
        {level.level}
      </span>
    </span>
  );
}
