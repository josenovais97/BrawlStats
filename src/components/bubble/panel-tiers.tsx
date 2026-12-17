'use client';

import { Ban } from 'lucide-react';
import Image from 'next/image';
import { useEffect, useMemo, useState } from 'react';

import {
  bracketLabel as leagueLabel,
  loadBracket,
  STORED_BRACKET,
  type BracketData,
} from '@/components/bubble/bracket-data';

import { useBans } from '@/components/bubble/bans-data';
import { BuildCard, useBuildCard } from '@/components/bubble/panel-build';
import { BalanceDot } from '@/components/bubble/panel-balance';
import { ModeMapChips, remember, STORED_MAP, STORED_MODE, useModeLabel } from '@/components/bubble/panel-chips';
import { usePanelI18n } from '@/components/bubble/panel-i18n';
import { panelTrack } from '@/lib/panel-telemetry';
import { useBubbleAccount } from '@/components/bubble/use-bubble-account';
import { canField } from '@/lib/bubble-account';
import {
  bracketBySlug,
  bracketForRankName,
  bracketIconUrl,
  RANK_BRACKETS,
  type RankBracket,
} from '@/lib/rank-brackets';
import { TIER_COLOR, TIER_ORDER } from '@/lib/tiers';
import type { Tier } from '@/types/stats';

/**
 * The panel's tier list, with a mode filter.
 *
 * Every mode's list is rendered by the server and switched here in the client,
 * rather than each filter being its own URL as it is on the site. Two reasons,
 * both particular to an overlay.
 *
 * Reading the mode from `searchParams` would opt the route out of caching
 * entirely — the trap that cost this project a month of Vercel allowance — and
 * one cached URL is the whole reason the panel is cheap to serve.
 *
 * And a filter used mid-draft cannot cost a page load. The reader has seconds
 * and is on mobile data with the game running underneath; a tap that swaps
 * arrays already in memory is the difference between a tool and a nuisance.
 * The payload is trimmed to what the panel draws — id, name, score, art — so
 * carrying every mode at once costs tens of kilobytes, not hundreds.
 */

export interface PanelEntry {
  brawlerId: number;
  brawlerName: string;
  metaScore: number | null;
  tier: Tier;
  imageUrl: string;
}

/** One brawler's record on one Ranked map. */
export interface PanelMapPick {
  brawlerId: number;
  brawlerName: string;
  imageUrl: string;
  /** Baseline-adjusted, shrunk. What the ordering uses. */
  score: number;
  /** The same brawler's form across all Ranked maps, for the delta. */
  overallScore: number;
  /** Decided battles sampled on this map. */
  battles: number;
  /** Share of this map's sampled battles. How likely it is to be taken. */
  pickRate: number;
  /** Per-rank lists only: battles on this map at every rank. */
  allBattles?: number;
}

export interface PanelMap {
  mapName: string;
  mode: string;
  picks: PanelMapPick[];
}

export interface PanelMode {
  /** The API's mode key, or `null` for the combined list. */
  key: string | null;
  label: string;
  /**
   * The mode's own icon, or null for the combined list.
   *
   * On the mode chips, not the map chips. A map layout shrunk to chip size is
   * a smudge nobody can match against the draft screen, while a mode icon is
   * the one picture every player already reads at a glance -- it is the badge
   * the game itself shows in the corner of the draft.
   */
  icon: string | null;
  entries: PanelEntry[];
  /** Ranked maps in this mode. Empty on the combined list. */
  maps: PanelMap[];
}

/**
 * Brawlers drawn per tier.
 *
 * Eight fits one row at the panel's landscape width and two in portrait, which
 * keeps every tier visible in a window only ~370dp tall when the phone is held
 * the way the game is played. D holds forty-odd; drawing them all would push S
 * off the top of the screen to show the brawlers nobody is choosing.
 */
const SHOWN_PER_TIER = 8;

/**
 * Map picks shown before "show more".
 *
 * Ten is the useful answer almost always; the rest matter when a draft has
 * eaten the top of the list, which is rare enough that it should not cost
 * everyone else a longer scroll in a panel floating over the game.
 */
const SHOWN_MAP_PICKS = 10;
/** A map's picks or bans: two to a row with the phone on its side, one when it is upright. */
const GRID = 'mx-1 grid grid-cols-1 gap-1.5 @min-[25rem]:grid-cols-2';

/** A brawler banned in at least this share of games wears it on its portrait. */
const BAN_BADGE = 0.1;

type BracketLists = BracketData;


export function PanelTiers({
  modes,
  windowDays,
  trend = {},
}: {
  modes: PanelMode[];
  windowDays: number;
  /** The week's biggest risers (1) and fallers (-1); see lib/meta-changes panelTrend. */
  trend?: Record<number, 1 | -1>;
}) {
  const [active, setActive] = useState<string | null>(null);
  const [map, setMap] = useState<string | null>(null);

  /*
   * Whose roster to filter for, configured in the Android app.
   *
   * Null when nobody has set a tag, which is the state the overlay shipped in:
   * every list then renders exactly as it always did.
   */
  const account = useBubbleAccount();
  const { t, name } = usePanelI18n();
  const modeName = useModeLabel();

  /*
   * Which rank's lobbies the list is built from.
   *
   * A saved choice wins. Without one, the player's own bracket once their
   * roster says what rank they are -- the whole point is that a Diamond
   * player sees the Diamond meta without having to know the option exists.
   * Null is "all ranks", which is also what a panel with no tag shows.
   */
  const [bracket, setBracket] = useState<string | null>(null);
  const [chosen, setChosen] = useState<boolean | null>(null);
  const [bracketLists, setBracketLists] = useState<Record<string, BracketLists | 'error'>>({});

  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(STORED_BRACKET);
      // eslint-disable-next-line react-hooks/set-state-in-effect
      setChosen(saved !== null);
      if (saved !== null) setBracket(bracketBySlug(saved)?.slug ?? null);
    } catch {
      setChosen(false);
    }
  }, []);

  useEffect(() => {
    if (chosen !== false) return;
    const own = bracketForRankName(account.rankName);
    // eslint-disable-next-line react-hooks/set-state-in-effect
    if (own) setBracket(own.slug);
  }, [chosen, account.rankName]);

  useEffect(() => {
    if (!bracket || bracketLists[bracket]) return;
    loadBracket(bracket)
      .then((data) => setBracketLists((prev) => ({ ...prev, [bracket]: data })))
      .catch(() => setBracketLists((prev) => ({ ...prev, [bracket]: 'error' })));
  }, [bracket, bracketLists]);

  // Who gets banned at this rank (2026-11-25).
  const bans = useBans(bracket);
  const banRate = useMemo(() => new Map(bans?.all ?? []), [bans]);
  const everyone = useMemo(
    () => new Map((modes.find((m) => m.key === null)?.entries ?? []).map((e) => [e.brawlerId, e])),
    [modes],
  );

  const chooseBracket = (slug: string | null) => {
    setBracket(slug);
    setChosen(true);
    remember(STORED_BRACKET, slug ?? 'all');
    panelTrack('panel_bracket', { bracket: slug ?? 'all' });
  };

  /** The game's league names, so the chips read like the game's own badges. */
  const bracketLabel = (b: RankBracket) => leagueLabel(b, name);
  const fieldable = (id: number) =>
    account.owned === null || canField(account.owned, id, account.filter);
  /* Only ever true with an account configured, so the unconfigured panel is
     untouched by the setting. */
  const hiding = account.owned !== null && account.hide;

  /*
   * The choice outlives the panel.
   *
   * Every tap on the bubble builds a fresh WebView, so without this the filter
   * reset to All each time it opened — and someone queueing Knockout all
   * evening would re-pick Knockout on every single draft. Read in an effect
   * rather than in the initial state so the server and client render the same
   * markup on the first pass.
   */
  useEffect(() => {
    try {
      const savedMap = window.localStorage.getItem(STORED_MAP);
      const saved = window.localStorage.getItem(STORED_MODE);
      if (!saved || !modes.some((m) => m.key === saved)) return;

      /*
       * Reading a browser store is the "synchronise with an external system"
       * case effects exist for: the value cannot be known during render, and
       * seeding it into initial state instead would make the server and the
       * client disagree about which chip is pressed. It runs once, so the
       * cascading render the rule guards against is a single extra pass.
       */
      // eslint-disable-next-line react-hooks/set-state-in-effect
      setActive(saved);

      const mode = modes.find((m) => m.key === saved);
      if (savedMap && mode?.maps.some((m) => m.mapName === savedMap)) setMap(savedMap);
    } catch {
      // Private windows and blocked site data both throw on access. A filter
      // that starts on All is a fine outcome; a panel that fails to render is
      // not.
    }
  }, [modes]);

  const choose = (key: string | null) => {
    setActive(key);
    // A map belongs to a mode; carrying it across would show Brawl Ball picks
    // under a Knockout heading.
    setMap(null);
    remember(STORED_MODE, key);
    remember(STORED_MAP, null);
  };

  const chooseMap = (name: string | null) => {
    if (name) panelTrack('panel_map', { tab: 'meta', mode: active ?? 'all', map: name });
    setMap(name);
    remember(STORED_MAP, name);
  };

  const current = modes.find((m) => m.key === active) ?? modes[0];
  const currentMap = current.maps.find((m) => m.mapName === map) ?? null;

  // The bracket's list for this mode, when it has one. Loading shows the
  // all-ranks list dimmed; a mode too thin at this rank shows all ranks and
  // says so.
  const loadedLists = bracket ? bracketLists[bracket] : undefined;
  const bracketList =
    loadedLists && loadedLists !== 'error' ? loadedLists.lists[current.key ?? 'all'] : undefined;
  // The map's picks at this rank, when the rank has them; else all ranks.
  const bracketMapPicks =
    currentMap && loadedLists && loadedLists !== 'error'
      ? loadedLists.maps[`${currentMap.mode}|${currentMap.mapName}`]
      : undefined;
  const shownMap =
    currentMap && bracketMapPicks && bracketMapPicks.length > 0
      ? { ...currentMap, picks: bracketMapPicks }
      : currentMap;
  const bracketLoading = bracket !== null && loadedLists === undefined;
  const bracketThin = bracket !== null && loadedLists !== undefined && !bracketList;
  const entries = bracketList?.entries ?? current.entries;
  const activeBracket = bracketBySlug(bracket);
  // The brawler card's "Best maps" reads the same per-rank map lists the Meta
  // tab shows, so a brawler at #1 on a map at your rank says so there too.
  const cardModes = useMemo(() => {
    if (!loadedLists || loadedLists === 'error') return modes;
    return modes.map((m) =>
      m.key === null
        ? m
        : {
            ...m,
            maps: m.maps.map((mp) => {
              const picks = loadedLists.maps[`${mp.mode}|${mp.mapName}`];
              return picks && picks.length > 0 ? { ...mp, picks } : mp;
            }),
          },
    );
  }, [modes, loadedLists]);

  /*
   * The tapped brawler's build, fetched rather than pre-rendered.
   *
   * Cached per brawler for the life of the panel, because the same few names
   * get tapped repeatedly across a draft and a second request would show a
   * spinner for something already on screen a moment ago.
   */
  const { open, build, cardRef, toggle, close } = useBuildCard<PanelEntry>();
  const show = (entry: PanelEntry) => {
    if (open?.brawlerId !== entry.brawlerId) {
      panelTrack('panel_build', { tab: 'meta', brawler: entry.brawlerName });
    }
    toggle(entry);
  };
  const openId = open?.brawlerId ?? null;

  const byTier = new Map<Tier, PanelEntry[]>();
  for (const entry of entries) {
    const bucket = byTier.get(entry.tier) ?? [];
    bucket.push(entry);
    byTier.set(entry.tier, bucket);
  }

  return (
    <>
      {bracketThin && activeBracket && !currentMap ? (
        <p className="mx-1 mb-2 text-[10px] leading-snug text-muted">
          {t('bracket.thin', { rank: bracketLabel(activeBracket) })}
        </p>
      ) : null}

      {/* Shared with Team comp, so both tabs keep the same mode and map. A
          mode is too coarse to draft on -- Ranked hands you one map out of
          its pool -- which is why the maps appear once a mode is chosen. */}
      <ModeMapChips
        modes={modes}
        mode={current}
        map={currentMap?.mapName ?? null}
        onMode={choose}
        onMap={chooseMap}
        rank={{
          // The rank row folds into the picker's line (owner, 2026-11-06):
          // the game's league badge and name, the whole row behind Change.
          summary: activeBracket ? (
            <>
              <Image src={bracketIconUrl(activeBracket)} alt="" width={16} height={16} className="size-4 shrink-0 object-contain" unoptimized />
              {bracketLabel(activeBracket)}
            </>
          ) : (
            t('bracket.all')
          ),
          row: (close) => (
      <div role="group" aria-label={t('bracket.title')} className="flex flex-wrap items-center gap-1 px-1 pb-2 text-[11px]">
          <button
            type="button"
            onClick={() => {
              chooseBracket(null);
              close();
            }}
            aria-pressed={bracket === null}
            className={`px-2 py-1 leading-tight ${bracket === null ? 'bz-chip-on' : 'bz-chip'}`}
          >
            {t('bracket.all')}
          </button>
          {RANK_BRACKETS.map((b) => {
            const on = bracket === b.slug;
            return (
              <button
                key={b.slug}
                type="button"
                onClick={() => {
                  chooseBracket(b.slug);
                  close();
                }}
                aria-pressed={on}
                className={`inline-flex items-center gap-1 px-1.5 py-1 leading-tight ${on ? 'bz-chip-on' : 'bz-chip'}`}
              >
                <Image
                  src={bracketIconUrl(b)}
                  alt=""
                  width={16}
                  height={16}
                  className={`size-4 shrink-0 object-contain ${on ? '' : 'opacity-85'}`}
                  unoptimized
                />
                {bracketLabel(b)}
              </button>
            );
          })}
        </div>
          ),
        }}
      />

      {shownMap ? (
        <MapPicks
          key={`${shownMap.mapName}|${bracket ?? 'all'}`}
          map={shownMap}
          rankLabel={shownMap !== currentMap && activeBracket ? bracketLabel(activeBracket) : null}
          onPick={show}
          openId={openId}
          fieldable={fieldable}
          filtering={account.owned !== null}
          hiding={hiding}
          bans={bans?.maps[shownMap.mapName]?.bans ?? null}
          bansWide={bans?.maps[shownMap.mapName]?.wide ?? false}
          everyone={everyone}
          note={
            currentMap && bracket && activeBracket
              ? shownMap !== currentMap
                ? t('bracket.mapsAdjusted', { rank: bracketLabel(activeBracket) })
                : t('bracket.mapsAllRanks')
              : null
          }
        />
      ) : entries.length === 0 ? (
        <p className="px-2 py-6 text-center text-xs text-muted">
          {t('meta.emptyMode', { mode: modeName(current) })}
        </p>
      ) : (
        <ul className={`space-y-2 transition-opacity ${bracketLoading ? 'opacity-50' : ''}`}>
          {TIER_ORDER.map((tier) => {
            const entries = byTier.get(tier) ?? [];
            if (entries.length === 0) return null;
            return (
              <TierStrip
                key={tier}
                tier={tier}
                entries={entries}
                onPick={show}
                openId={openId}
                fieldable={fieldable}
                hiding={hiding}
                trend={trend}
                banRate={banRate}
              />
            );
          })}
        </ul>
      )}

      {/* What the list is, under it (1.43): the heading used to sit above the
          picker and cost a row before the first brawler. */}
      <p className="px-1 pt-2 text-[10px] text-muted">
        {t('meta.heading')} · {t('common.lastDays', { n: bracketList?.days ?? windowDays })}
      </p>

      {open ? (
        <BuildCard
          ref={cardRef}
          entry={open}
          build={build}
          modes={cardModes}
          onPickBrawler={(id) => {
            const next = modes.find((m) => m.key === null)?.entries.find((e) => e.brawlerId === id);
            if (next) toggle(next);
          }}
          onPickMap={(modeKey, mapName) => {
            close();
            choose(modeKey);
            chooseMap(mapName);
          }}
          onClose={close}
        />
      ) : null}
    </>
  );
}

function TierStrip({
  tier,
  entries,
  onPick,
  openId,
  fieldable,
  hiding,
  trend,
  banRate,
}: {
  tier: Tier;
  entries: PanelEntry[];
  onPick: (entry: PanelEntry) => void;
  openId: number | null;
  /** True when this account can field the brawler under the current filter. */
  fieldable: (brawlerId: number) => boolean;
  /** Remove what cannot be fielded rather than dimming it. */
  hiding: boolean;
  trend: Record<number, 1 | -1>;
  /** Share of games each is banned in at this rank. */
  banRate: Map<number, number>;
}) {
  const color = TIER_COLOR[tier];
  const { t, name } = usePanelI18n();

  /*
   * Hiding filters the row, and the count beside the tier letter counts what
   * is drawn. A count that still said forty over a row of six would be the
   * panel contradicting itself on the same line.
   */
  const visible = hiding ? entries.filter((e) => fieldable(e.brawlerId)) : entries;
  if (visible.length === 0) return null;

  return (
    <li className="bz-panel overflow-hidden">
      <div className="flex items-stretch">
        {/* The same lit band the site's tier rows use, at panel scale. */}
        <div
          className="flex w-9 shrink-0 flex-col items-center justify-center gap-0.5 py-1.5"
          style={{
            background: `linear-gradient(155deg, color-mix(in srgb, ${color} 52%, transparent) 0%, color-mix(in srgb, ${color} 14%, transparent) 65%, transparent 100%)`,
            boxShadow: `inset -1px 0 0 color-mix(in srgb, ${color} 45%, transparent)`,
          }}
        >
          <span
            className="display text-2xl leading-none"
            style={{ color, textShadow: `0 0 18px color-mix(in srgb, ${color} 60%, transparent)` }}
          >
            {tier}
          </span>
          <span className="text-[10px] font-bold tabular-nums text-muted">{visible.length}</span>
        </div>

        <div className="flex flex-1 flex-wrap content-start gap-x-1.5 gap-y-1 p-1.5">
          {visible.slice(0, SHOWN_PER_TIER).map((entry) => (
            <button
              key={entry.brawlerId}
              type="button"
              onClick={() => onPick(entry)}
              aria-pressed={openId === entry.brawlerId}
              className="w-10 text-center"
            >
              {/* Dimmed, not removed, and the order never changes.
                  Hiding would make the tier counts lie, and a reader who knows
                  the meta would think the panel was broken. Someone also
                  levels brawlers between drafts, so what they cannot field
                  today is a thing they might want to see. */}
              <span className="relative block">
              <Image
                src={entry.imageUrl}
                alt={name(entry.brawlerName)}
                width={40}
                height={40}
                className={`size-10 rounded-lg bg-surface-2 transition-shadow ${
                  openId === entry.brawlerId ? 'ring-2 ring-brand' : ''
                } ${fieldable(entry.brawlerId) ? '' : 'opacity-25 grayscale'}`}
                loading="lazy"
                unoptimized
              />
              <BalanceDot brawlerId={entry.brawlerId} />
              {/* Banned often enough that it may not be there to pick (2026-11-25). */}
              {(banRate.get(entry.brawlerId) ?? 0) >= BAN_BADGE ? (
                <span
                  className="absolute -end-1 -top-1 inline-flex items-center gap-px rounded border border-black/70 bg-defeat px-0.5 text-[8px] font-black leading-[11px] tabular-nums text-white"
                  title={t('meta.bannedIn', { n: Math.round((banRate.get(entry.brawlerId) ?? 0) * 100) })}
                >
                  <Ban className="size-2" strokeWidth={3.5} aria-hidden />
                  {Math.round((banRate.get(entry.brawlerId) ?? 0) * 100)}%
                </span>
              ) : null}
              </span>
              <p className="truncate text-[9px] font-semibold leading-tight">
                {name(entry.brawlerName)}
              </p>
              <p className="text-[10px] font-black tabular-nums leading-none" style={{ color }}>
                {entry.metaScore?.toFixed(1) ?? '–'}
                {trend[entry.brawlerId] ? (
                  <span
                    className={trend[entry.brawlerId] === 1 ? 'text-victory' : 'text-defeat'}
                    title={t(trend[entry.brawlerId] === 1 ? 'trend.up' : 'trend.down')}
                  >
                    {trend[entry.brawlerId] === 1 ? '↑' : '↓'}
                  </span>
                ) : null}
              </p>
            </button>
          ))}

          {visible.length > SHOWN_PER_TIER ? (
            <span className="self-center px-1 text-[10px] font-semibold text-muted">
              +{visible.length - SHOWN_PER_TIER}
            </span>
          ) : null}
        </div>
      </div>
    </li>
  );
}

/**
 * What owners of this brawler have unlocked.
 *
 * Deliberately not called "most used". The game's API publishes what a player
 * *owns* on a brawler and nothing about what they took into a match — there is
 * no usage field anywhere in the player or battle payloads — so a card headed
 * "most used build" would be describing a measurement nobody has.
 *
 * Star power, gadget and two gears — the shape of an actual loadout. The two
 * abilities are usually near 50%, because owners hold both, and the share is
 * printed rather than the row hidden so that reads as the tie it is. Gears are
 * the part that is genuinely a choice: two from nineteen, paid for in coins,
 * so what owners bought is a revealed preference worth ranking.
 */
/**
 * The best picks on one map, ranked.
 *
 * A list rather than tier bands. Tiers are a way of grouping ninety brawlers
 * into something readable; on a single map there are ten names and an order,
 * and the order is the answer — a reader mid-draft wants "who is best here",
 * not "who is roughly in the same bracket here".
 *
 * The delta against the brawler's own Ranked form is the only genuinely
 * map-specific claim on the row, so it is the thing given colour. A brawler
 * that is strong everywhere is not a map pick; one that is better *here* than
 * it usually is, is.
 */
const signed = (edge: number) => `${edge >= 0.005 ? '+' : edge <= -0.005 ? '−' : '±'}${Math.abs(edge * 100).toFixed(1)}`;

function MapPicks({
  map,
  rankLabel,
  onPick,
  openId,
  fieldable,
  filtering,
  hiding,
  bans,
  bansWide,
  everyone,
  note,
}: {
  map: PanelMap;
  /** The rank a per-rank list is for; its battle counts say both numbers. */
  rankLabel: string | null;
  onPick: (entry: PanelEntry) => void;
  openId: number | null;
  fieldable: (brawlerId: number) => boolean;
  /** Whether an account is configured at all, so the banner can stay quiet. */
  filtering: boolean;
  /** Remove what cannot be fielded rather than dimming it. */
  hiding: boolean;
  /** Share of this map's games each brawler is banned in; null when too few. */
  bans: [number, number][] | null;
  /** The map's bans come from more ranks than the one chosen. */
  bansWide: boolean;
  everyone: Map<number, PanelEntry>;
  /** What the list counts, said under it: above, it cost a row of picks. */
  note: string | null;
}) {
  const [expanded, setExpanded] = useState(false);
  /*
   * Picks is filtered to what you can take; Bans is not.
   *
   * You ban what the enemy might pick, which has nothing to do with your own
   * roster — a ban list narrowed to brawlers you own would be answering a
   * different question from the one it is named after.
   */
  const [tab, setTab] = useState<'picks' | 'bans'>('picks');
  const { t, name } = usePanelI18n();

  if (map.picks.length === 0) {
    return (
      <p className="px-2 py-6 text-center text-xs leading-relaxed text-muted">
        {t('meta.emptyMap', { map: name(map.mapName) })}
      </p>
    );
  }

  /*
   * Bans are never filtered by what you own, and never hidden. The enemy's
   * options are the enemy's options.
   */
  const source =
    tab === 'bans' || !hiding ? map.picks : map.picks.filter((p) => fieldable(p.brawlerId));
  const shown = expanded ? source : source.slice(0, SHOWN_MAP_PICKS);

  /*
   * The bans people really make here (2026-11-25), most banned first, joined
   * to how each does when it gets through. Before there were bans to read,
   * this tab was the picks list again with pick rates.
   */
  const banRows =
    bans && bans.length >= 5
      ? bans
          .filter(([id, rate]) => rate >= 0.01 && (everyone.has(id) || map.picks.some((p) => p.brawlerId === id)))
          .map(([id, rate]) => ({ id, rate, pick: map.picks.find((p) => p.brawlerId === id) ?? null }))
      : null;
  const hidden = expanded ? 0 : Math.max(0, (tab === 'bans' && banRows ? banRows.length : source.length) - SHOWN_MAP_PICKS);

  /*
   * The best pick this account can actually take, which is the answer someone
   * with eight seconds wants. Found across the WHOLE list rather than the ten
   * shown: the point of the line is that it saves you scrolling, and it cannot
   * do that if it only looks at what is already on screen.
   */
  const best =
    filtering && tab === 'picks' ? map.picks.find((p) => fieldable(p.brawlerId)) : undefined;

  return (
    <>
    {/* Two questions, not two views of one. Picks answers "what do I take",
        which depends on your roster; Bans answers "what do I take away",
        which depends on theirs. */}
    <div className="@container">
    <div className="mx-1 mb-2 flex items-center gap-1.5">
      {(['picks', 'bans'] as const).map((key) => (
        <button
          key={key}
          type="button"
          onClick={() => {
            setTab(key);
            setExpanded(false);
          }}
          aria-pressed={tab === key}
          className={`shrink-0 px-3 py-1 text-[12px] leading-tight ${tab === key ? 'bz-chip-on' : 'bz-chip'}`}
        >
          {key === 'bans' ? t('meta.ban') : t('meta.pick')}
        </button>
      ))}
      {/* Beside the two, not on rows of their own (2026-12-15): the window is
          ~290 px tall on a phone held sideways, and the list is the answer. */}
      {tab === 'bans' ? (
        <p className="line-clamp-2 min-w-0 flex-1 text-[10px] font-semibold leading-tight text-muted">
          {t(banRows ? 'meta.banRates' : 'meta.banExplain')}
          {banRows && bansWide ? ` · ${t('bracket.all')}` : ''}
        </p>
      ) : filtering ? (
        <p className="line-clamp-2 min-w-0 flex-1 ps-1 text-[11px] font-semibold leading-tight text-muted">
          {best ? (
            <>
              {t('meta.yourBest')}{' '}
              <span className="font-black text-brand">{name(best.brawlerName)}</span>
            </>
          ) : (
            t('meta.noneMatch')
          )}
        </p>
      ) : null}
      {/* What the second number is, once, where the rows only have room for the number. */}
      {tab === 'picks' ? (
        <span className="ms-auto hidden shrink-0 text-[10px] text-muted @min-[25rem]:inline">{t('meta.vsUsual', { n: '±' })}</span>
      ) : null}
    </div>
    </div>

    {tab === 'bans' && banRows ? (
      <div className="@container">
      <ol className={GRID}>
        {(expanded ? banRows : banRows.slice(0, SHOWN_MAP_PICKS)).map((row, index) => {
          const entry = everyone.get(row.id);
          const label = row.pick?.brawlerName ?? entry?.brawlerName ?? '';
          const art = row.pick?.imageUrl ?? entry?.imageUrl ?? '';
          return (
            <li key={row.id} className="bz-panel">
              <button
                type="button"
                onClick={() => onPick({ brawlerId: row.id, brawlerName: label, metaScore: entry?.metaScore ?? null, tier: entry?.tier ?? 'S', imageUrl: art })}
                aria-pressed={openId === row.id}
                className="flex w-full items-center gap-1.5 px-1.5 py-1 text-start"
              >
                <span
                  aria-hidden
                  className={`grid size-5 shrink-0 place-items-center rounded-full text-[10px] font-black tabular-nums ${
                    index === 0 ? 'bg-defeat text-white' : index < 3 ? 'bg-surface-3 text-foreground' : 'text-muted'
                  }`}
                >
                  {index + 1}
                </span>
                <Image
                  src={art}
                  alt=""
                  width={30}
                  height={30}
                  className={`size-[30px] shrink-0 rounded-md bg-surface-2 ${openId === row.id ? 'ring-2 ring-brand' : ''}`}
                  loading="lazy"
                  unoptimized
                />
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-xs font-bold leading-tight">{name(label)}</span>
                  <span className="mt-0.5 block h-1.5 overflow-hidden rounded-full bg-black/30">
                    <span className="block h-full rounded-full bg-defeat" style={{ width: `${Math.max(2, Math.round(row.rate * 100))}%` }} />
                  </span>
                </span>
                <span className="shrink-0 text-end">
                  <span className="block text-[12px] font-black tabular-nums leading-tight text-defeat">{(row.rate * 100).toFixed(1)}%</span>
                  <span className="block text-[10px] tabular-nums leading-tight text-muted">
                    {row.pick ? `${(row.pick.score * 100).toFixed(1)}% ${t('history.win').toLowerCase()}` : '–'}
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ol>
      </div>
    ) : (
    <div className="@container">
    <ol className={GRID}>
      {shown.map((pick, index) => {
        const edge = pick.score - pick.overallScore;
        const own = tab === 'bans' || fieldable(pick.brawlerId);
        return (
          <li key={pick.brawlerId} className={`bz-panel ${own ? '' : 'opacity-40'}`}>
            <button
              type="button"
              onClick={() =>
                onPick({
                  brawlerId: pick.brawlerId,
                  brawlerName: pick.brawlerName,
                  metaScore: null,
                  tier: 'S',
                  imageUrl: pick.imageUrl,
                })
              }
              aria-pressed={openId === pick.brawlerId}
              className="flex w-full items-center gap-1.5 px-1.5 py-1 text-start"
            >
              <span
                aria-hidden
                className={`grid size-5 shrink-0 place-items-center rounded-full text-[10px] font-black tabular-nums ${
                  index === 0
                    ? 'bg-brand text-brand-ink'
                    : index === 1
                      ? 'bg-surface-3 text-foreground'
                      : index === 2
                        ? 'bg-[#8a5a2b] text-[#ffe6c7]'
                        : 'text-muted'
                }`}
              >
                {index + 1}
              </span>

              <span className="relative shrink-0">
              <Image
                src={pick.imageUrl}
                alt=""
                width={30}
                height={30}
                className={`size-[30px] shrink-0 rounded-md bg-surface-2 ${
                  openId === pick.brawlerId ? 'ring-2 ring-brand' : ''
                }`}
                loading="lazy"
                unoptimized
              />
              <BalanceDot brawlerId={pick.brawlerId} />
              </span>

              <span className="min-w-0 flex-1">
                <span className="block truncate text-xs font-bold leading-tight">
                  {name(pick.brawlerName)}
                </span>
                {/* Sample size is never hidden: on a per-map split it is the
                    difference between a signal and a coin flip. */}
                {/* Sample size on Pick, pick rate on Ban.
                    They answer the two different questions the tabs ask: "can
                    I trust this number" when choosing, and "will it even be
                    there" when banning. */}
                <span className="block truncate text-[10px] tabular-nums leading-tight text-muted">
                  {tab === 'bans' ? (
                    t('meta.pickedHere', { n: (pick.pickRate * 100).toFixed(1) })
                  ) : rankLabel && pick.allBattles !== undefined ? (
                    // Two to a row there is room for one count: the rank's own.
                    <>
                      <span className="@min-[25rem]:hidden">
                        {t('meta.battlesAtRank', { n: pick.battles, rank: rankLabel, all: pick.allBattles })}
                      </span>
                      <span className="hidden @min-[25rem]:inline">{t('meta.battlesHere', { n: pick.battles })}</span>
                    </>
                  ) : (
                    t('meta.battlesHere', { n: pick.battles })
                  )}
                </span>
              </span>

              <span className="shrink-0 text-end">
                <span className="block text-[12px] font-black tabular-nums leading-tight text-victory">
                  {(pick.score * 100).toFixed(1)}%
                </span>
                <span
                  className={`block text-[10px] tabular-nums leading-tight ${
                    edge >= 0.005 ? 'text-victory/80' : 'text-muted'
                  }`}
                >
                  <span className="@min-[25rem]:hidden">{t('meta.vsUsual', { n: signed(edge) })}</span>
                  <span className="hidden @min-[25rem]:inline">{signed(edge)}</span>
                </span>
              </span>
            </button>
          </li>
        );
      })}
    </ol>
    </div>
    )}

    {hidden > 0 ? (
      <button
        type="button"
        onClick={() => setExpanded(true)}
        className="bz-chip mt-2 w-full px-2 py-1.5 text-[12px]"
      >
        {t('meta.showMore', { n: hidden })}
      </button>
    ) : null}
    {note ? <p className="px-1 pt-2 text-[10px] leading-snug text-muted">{note}</p> : null}
    </>
  );
}
