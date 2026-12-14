'use client';

import Image from 'next/image';
import { useEffect, useMemo, useState } from 'react';

import { BrawlerPicker } from '@/components/challenge/brawler-picker';
import { ClassIcon, GadgetIcon, StarPowerIcon } from '@/components/game-icons';
import { type Clue, type GuessResult, type Known, knownClues } from '@/lib/brawldle';
import type { PickerEntry } from '@/lib/brawldle-data';
import {
  type DailyStats,
  EMPTY_STATS,
  averageGuesses,
  currentStreak,
  formatCountdown,
  msUntilReset,
  oneShots,
  recordResult,
} from '@/lib/brawldle-stats';
import { TIER_COLOR } from '@/lib/tiers';
import type { Tier } from '@/types/stats';
import { useT } from '@/components/i18n/use-t';
import { appShare, copyText } from '@/lib/app-share';

/**
 * The board.
 *
 * State lives in `localStorage`, keyed by date, so a player can close the tab
 * and come back — and so the puzzle cannot be replayed by refreshing, which is
 * most of what makes a daily a daily. Nothing is stored server-side and there
 * is no account, which is the same bargain the rest of the site makes.
 *
 * Every read and write is wrapped: storage throws in a private window and in
 * some embedded browsers, and a puzzle that refuses to load because it cannot
 * remember is worse than one that forgets.
 */

const VERDICT_CLASS: Record<Clue['verdict'], string> = {
  hit: 'bg-emerald-500/20 border-emerald-400/60 text-emerald-100',
  near: 'bg-amber-400/20 border-amber-300/60 text-amber-100',
  miss: 'bg-rose-500/15 border-rose-400/40 text-rose-100',
};

/** What each clue is called over its tile. */
const CLUE: Record<Clue['key'], { label: string }> = {
  rarity: { label: 'Rarity' },
  class: { label: 'Class' },
  movement: { label: 'Movement' },
  range: { label: 'Range' },
  reload: { label: 'Reload' },
  released: { label: 'Released' },
  tier: { label: 'Tier' },
};

/** The clue values that are words, listed so the dictionaries carry them (scripts/i18n-keys). */
export const CLUE_WORDS = [
  { label: 'Common' }, { label: 'Rare' }, { label: 'Super Rare' }, { label: 'Epic' }, { label: 'Mythic' }, { label: 'Legendary' }, { label: 'Ultra Legendary' },
  { label: 'Very Slow' }, { label: 'Slow' }, { label: 'Normal' }, { label: 'Fast' }, { label: 'Very Fast' },
  { label: 'Very Short' }, { label: 'Short' }, { label: 'Long' }, { label: 'Very Long' },
  { label: 'Damage Dealer' }, { label: 'Tank' }, { label: 'Marksman' }, { label: 'Artillery' }, { label: 'Controller' }, { label: 'Assassin' }, { label: 'Support' },
  { label: 'Unranked' },
];

const ARROW: Record<'up' | 'down', string> = { up: '▲', down: '▼' };

interface Saved {
  date: string;
  results: GuessResult[];
  solved: boolean;
}

function load(date: string): Saved | null {
  try {
    const raw = localStorage.getItem('brawlzone-daily');
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Saved;
    return parsed?.date === date ? parsed : null;
  } catch {
    return null;
  }
}

function save(state: Saved) {
  try {
    localStorage.setItem('brawlzone-daily', JSON.stringify(state));
  } catch {
    /* Private window, or storage disabled. The game still plays. */
  }
}

/*
 * Stats live under their own key, not inside the board.
 *
 * The board is wiped every midnight when the date no longer matches; a streak
 * has to survive that, and burying it in a record that is designed to be
 * discarded is how it would not.
 */
const STATS_KEY = 'brawlzone-daily-stats';

function loadStats(): DailyStats {
  try {
    const raw = localStorage.getItem(STATS_KEY);
    if (!raw) return EMPTY_STATS;
    return { ...EMPTY_STATS, ...(JSON.parse(raw) as Partial<DailyStats>) };
  } catch {
    return EMPTY_STATS;
  }
}

function saveStats(stats: DailyStats) {
  try {
    localStorage.setItem(STATS_KEY, JSON.stringify(stats));
  } catch {
    /* As above: a lost streak is better than a broken game. */
  }
}

/**
 * One clue.
 *
 * A word alone makes the player do the work: "Fast" means nothing until you
 * remember there are five speeds and that Fast is the fourth. The meter shows
 * that, so the tile answers "how close" at a glance and the word only confirms
 * it. Ordered clues get a meter; rarity and tier also get the game's own
 * colour, so an Epic tile looks Epic.
 */
function ClueTile({ clue, animate, delayMs }: { clue: Clue; animate: boolean; delayMs: number }) {
  const t = useT();
  const tint =
    clue.key === 'tier' && clue.value in TIER_COLOR
      ? TIER_COLOR[clue.value as Tier]
      : clue.color;

  return (
    <div
      style={animate ? { animationDelay: `${delayMs}ms` } : undefined}
      className={`flex min-h-[3.75rem] flex-col items-center justify-center gap-0.5 rounded-xl border-2 px-1 py-1.5 text-center ${
        VERDICT_CLASS[clue.verdict]
      } ${animate ? 'animate-clue-flip' : ''}`}
    >
      <span className="text-[10px] font-semibold leading-none opacity-70">{t(CLUE[clue.key].label)}</span>
      <span
        className="flex flex-wrap items-center justify-center gap-x-1 text-[12px] font-bold leading-tight"
        /* The game's own colour, but only as the text: tinting the whole tile
           would fight the green/amber/red, which is the thing the player is
           actually reading. */
        style={tint ? { color: tint } : undefined}
      >
        {/* A real per-class image, not a generic glyph. Returns null for a class
            it has no art for, so the tile falls back to the word alone. */}
        {clue.key === 'class' ? <ClassIcon name={clue.value} className="size-4" /> : null}
        {t(clue.value)}
        {clue.direction ? (
          <span aria-label={clue.direction === 'up' ? t('higher') : t('lower')} className="text-foreground opacity-80">
            {ARROW[clue.direction]}
          </span>
        ) : null}
      </span>
      {clue.scale ? (
        <span className="flex items-center gap-[3px]" aria-hidden>
          {Array.from({ length: clue.scale.of }, (_unused, n) => (
            <span
              key={n}
              className={`h-1 w-1.5 rounded-full ${
                n <= (clue.scale?.index ?? -1) ? 'bg-current opacity-90' : 'bg-current opacity-25'
              }`}
            />
          ))}
        </span>
      ) : null}
    </div>
  );
}

/**
 * The puzzle itself (2026-12-10): the mystery brawler and the seven things to
 * find out about it, on screen from the first second. The class is given away;
 * everything else fills in from the guesses (lib/brawldle knownClues).
 */
function MysteryCard({ known, guesses, answer }: { known: Known[]; guesses: number; answer: GuessResult['brawler'] | null }) {
  const t = useT();
  const found = known.filter((k) => k.value !== null).length;
  return (
    <div className="card relative overflow-hidden p-4">
      <div className="pointer-events-none absolute inset-0 bg-gradient-to-b from-amber-400/25 via-orange-500/10 to-transparent" />
      <div className="relative flex items-center gap-3">
        <div className="flex size-16 shrink-0 items-center justify-center overflow-hidden rounded-2xl border-2 border-brand/70 bg-surface-2">
          {answer?.imageUrl ? (
            <Image src={answer.imageUrl} alt={answer.name} width={64} height={64} className="animate-picture-reveal size-16" unoptimized />
          ) : (
            <Image src="/icons/daily-classic.png" alt="" width={48} height={48} className="size-12" unoptimized />
          )}
        </div>
        <div className="min-w-0 flex-1">
          <p className="label-game text-base capitalize">{answer ? answer.name.toLowerCase() : t('Who is today’s brawler?')}</p>
          <p className="text-xs text-muted">
            {guesses === 0
              ? t('The class is free. Tap a face to guess: every guess fills in more.')
              : t('{found} of {total} clues found', { found, total: known.length })}
          </p>
        </div>
      </div>
      <div className="relative mt-3 grid grid-cols-4 gap-1.5 *:last:col-span-2 sm:grid-cols-7 sm:*:last:col-span-1">
        {known.map((k) => {
          const range = k.value === null && (k.from !== null || k.to !== null);
          return (
            <div
              key={k.key}
              className={`flex min-h-[3.5rem] flex-col items-center justify-center gap-0.5 rounded-xl border-2 px-1 py-1.5 text-center ${
                k.value !== null ? VERDICT_CLASS.hit : range ? VERDICT_CLASS.near : 'border-border bg-surface-2/70'
              }`}
            >
              <span className="text-[10px] font-semibold leading-none opacity-70">{t(CLUE[k.key].label)}</span>
              {k.value !== null ? (
                <span className="flex flex-wrap items-center justify-center gap-x-1 text-[12px] font-bold leading-tight">
                  {k.key === 'class' ? <ClassIcon name={k.value} className="size-4" /> : null}
                  {t(k.value)}
                </span>
              ) : range ? (
                <span className="text-[11px] font-bold leading-tight">
                  {k.from !== null && k.to !== null ? `${t(k.from)} – ${t(k.to)}` : k.from !== null ? `${t(k.from)} +` : `≤ ${t(k.to ?? '')}`}
                </span>
              ) : (
                <span className="text-lg font-black leading-none text-muted">?</span>
              )}
            </div>
          );
        })}
      </div>
    </div>
  );
}

interface Hints {
  thresholds: { starPower: number; gadget: number };
  starPower: string | null;
  gadget: string | null;
  /** The answer's class, free from the start. */
  className?: string | null;
}

/**
 * Hints, as pictures.
 *
 * The star power at four guesses and the gadget at eight, drawn from the game
 * itself. Names are never fetched: "Come To Papa" is searchable and would end
 * the puzzle, where the icon is a memory test — which is what a hint is for.
 */
function HintPanel({ hints, guesses }: { hints: Hints | null; guesses: number }) {
  const t = useT();
  if (!hints) return null;
  const rows = [
    { key: 'sp', at: hints.thresholds.starPower, url: hints.starPower, label: t('Star power'), Icon: StarPowerIcon },
    { key: 'gd', at: hints.thresholds.gadget, url: hints.gadget, label: t('Gadget'), Icon: GadgetIcon },
  ];

  return (
    <div className="card flex flex-wrap items-center gap-4 p-4">
      {rows.map(({ key, at, url, label, Icon }) => {
        const left = at - guesses;
        return (
          <div key={key} className="flex items-center gap-3">
            <div className="flex size-12 items-center justify-center rounded-xl border border-border bg-surface-2">
              {url ? (
                <Image src={url} alt={t(label)} width={40} height={40} className="size-10" unoptimized />
              ) : (
                <Icon className="size-5 opacity-30" />
              )}
            </div>
            <div className="text-xs leading-tight">
              <p className="font-semibold">{t(label)}</p>
              <p className="text-muted">
                {url ? t('Revealed') : t('in {left} {v}', { left: left, v: left === 1 ? t('guess') : t('guesses', { n: left }) })}
              </p>
            </div>
          </div>
        );
      })}
    </div>
  );
}

/** A number with its label, the way the game shows a stat. */
function Stat({ value, label }: { value: string | number; label: string }) {
  const t = useT();
  return (
    <div className="flex flex-col items-center gap-0.5">
      <span className="text-2xl font-black tabular-nums leading-none">{value}</span>
      <span className="label-game text-xs text-muted">{t(label)}</span>
    </div>
  );
}

/**
 * The reason to come back.
 *
 * A daily without a streak is a puzzle you do once. The distribution is the
 * part people screenshot, so it is drawn as bars rather than listed as
 * numbers, and today's row is highlighted so a good result is legible at a
 * glance rather than found.
 */
function StatsPanel({
  stats,
  today,
  todayGuesses,
}: {
  stats: DailyStats;
  today: string;
  todayGuesses: number | null;
}) {
  const t = useT();
  const streak = currentStreak(stats, today);
  const avg = averageGuesses(stats);
  const counts = Object.entries(stats.distribution)
    .map(([k, v]) => [Number(k), v] as const)
    .sort((a, b) => a[0] - b[0]);
  const peak = counts.reduce((m, [, v]) => Math.max(m, v), 0);

  if (stats.played === 0) return null;

  return (
    <div className="card space-y-4 p-5">
      <div className="grid grid-cols-4 gap-2">
        <Stat value={stats.played} label={t('Played')} />
        <Stat
          value={stats.played > 0 ? `${Math.round((stats.won / stats.played) * 100)}%` : '—'}
          label={t('Won')}
        />
        <Stat value={streak} label={t('Streak')} />
        <Stat value={stats.best} label={t('Best')} />
      </div>

      {counts.length > 0 ? (
        <div className="space-y-1.5">
          <p className="label-game text-xs text-muted">{t('Guesses to solve')}</p>
          {counts.map(([guesses, times]) => (
            <div key={guesses} className="flex items-center gap-2 text-xs">
              <span className="w-4 shrink-0 text-right font-bold tabular-nums">{guesses}</span>
              <span className="flex-1">
                <span
                  className={`flex h-5 min-w-6 items-center justify-end rounded px-1.5 font-bold tabular-nums ${
                    todayGuesses === guesses
                      ? 'bg-emerald-500 text-[#0b0f1d]'
                      : 'bg-surface-2 text-foreground'
                  }`}
                  style={{ width: `${Math.max(12, Math.round((times / peak) * 100))}%` }}
                >
                  {times}
                </span>
              </span>
            </div>
          ))}
        </div>
      ) : null}

      <div className="flex flex-wrap gap-x-6 gap-y-1 text-xs text-muted">
        {avg !== null ? <span>{t('Average {v} guesses', { v: avg.toFixed(1) })}</span> : null}
        {oneShots(stats) > 0 ? (
          <span>{oneShots(stats) === 1 ? t('{stats} first-guess solve', { stats: oneShots(stats) }) : t('{stats} first-guess solves', { stats: oneShots(stats) })}
          </span>
        ) : null}
      </div>
    </div>
  );
}

export function ChallengeBoard({
  date,
  picker,
  onChange,
  onShare,
}: {
  date: string;
  picker: PickerEntry[];
  /** Where the board stands after each guess, for the daily hub's tabs. */
  onChange?: (state: { solved: boolean; guesses: number }) => void;
  /** The hub's share card for all three puzzles, instead of this board's grid. */
  onShare?: () => void;
}) {
  const t = useT();
  /*
   * One state object, hydrated once. `board === null` means localStorage has
   * not been read yet, which is a third state distinct from "no guesses" --
   * without it a solved board flashes empty on every load.
   */
  const [board, setBoard] = useState<Saved | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [hints, setHints] = useState<Hints | null>(null);
  const [stats, setStats] = useState<DailyStats | null>(null);
  const [yesterday, setYesterday] = useState<{ name: string; imageUrl: string | null } | null>(null);
  const [countdown, setCountdown] = useState<string | null>(null);

  /*
   * Read on mount rather than during render.
   *
   * localStorage does not exist on the server, so reading it in the render
   * body would make the server and the first client render disagree and
   * produce a hydration mismatch. An effect is the supported way to sync from
   * a browser-only store, which is what this is.
   *
   * eslint-disable below: the rule warns about cascading renders from setState
   * in an effect, which is aimed at state derivable from props. This is a
   * one-shot hydration from an external store and runs once per date.
   */
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setBoard(load(date) ?? { date, results: [], solved: false });
    setStats(loadStats());
  }, [date]);

  // Memoised so the `??` does not hand useMemo a fresh array every render.
  const results = useMemo(() => board?.results ?? [], [board]);
  const solved = board?.solved ?? false;
  const ready = board !== null;

  /*
   * The countdown only runs once the puzzle is done, which is the only time it
   * is an invitation rather than a distraction. One interval, cleared on
   * unmount: a second one per render is how a page starts eating battery.
   */
  useEffect(() => {
    if (!solved) return;
    const tick = () => setCountdown(formatCountdown(msUntilReset(new Date())));
    tick();
    const id = setInterval(tick, 1000);
    return () => clearInterval(id);
  }, [solved]);

  /* Yesterday's answer, fetched once the day is finished either way. */
  useEffect(() => {
    if (!solved) return;
    let cancelled = false;
    fetch('/api/brawldle/yesterday')
      .then((r) => (r.ok ? r.json() : null))
      .then((d) => {
        if (!cancelled && d?.brawler) setYesterday(d.brawler);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [solved]);

  /*
   * Hints are asked for by guess count, so this refires as the count changes
   * and a hint appears the moment it is earned. The endpoint returns the
   * thresholds even when nothing is unlocked, which is what lets the panel say
   * "in 3 guesses" rather than hiding until it has something.
   */
  useEffect(() => {
    if (!ready || solved) return;
    let cancelled = false;
    fetch(`/api/brawldle/hint?after=${results.length}`, { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then((data: Hints | null) => {
        if (!cancelled && data) setHints(data);
      })
      .catch(() => {
        /* A missing hint panel is not worth an error message. */
      });
    return () => {
      cancelled = true;
    };
  }, [ready, solved, results.length]);

  const guessed = useMemo(() => new Set(results.map((r) => r.brawler.slug)), [results]);

  const known = useMemo(() => knownClues(results, hints?.className ?? null), [results, hints]);

  async function submit(slug: string) {
    if (busy || solved) return;
    setBusy(true);
    setError(null);
    try {
      const res = await fetch(`/api/brawldle/guess?brawler=${encodeURIComponent(slug)}`, {
        cache: 'no-store',
      });
      if (!res.ok) {
        setError(res.status === 404 ? t('That is not a current brawler.') : t('Could not check that guess.'));
        return;
      }
      const data = (await res.json()) as GuessResult & { correct: boolean };
      const next: Saved = {
        date,
        results: [...results, data],
        solved: data.correct || solved,
      };
      setBoard(next);
      save(next);
      onChange?.({ solved: next.solved, guesses: next.results.length });

      /*
       * Counted the moment it is won, not on the next load. `recordResult` is
       * idempotent per date, so a refresh or a re-render cannot double it —
       * which is why the board is free to save on every guess.
       */
      if (data.correct) {
        setStats((prev) => {
          const updated = recordResult(prev ?? EMPTY_STATS, date, true, next.results.length);
          saveStats(updated);
          return updated;
        });
      }

    } catch {
      setError(t('Could not reach the server. Try again.'));
    } finally {
      setBusy(false);
    }
  }

  function share() {
    const square: Record<Clue['verdict'], string> = { hit: '🟩', near: '🟨', miss: '🟥' };
    const rows = results.map((r) => r.clues.map((c) => square[c.verdict]).join(''));
    const text = [
      `BrawlZone Daily ${date} — ${solved ? `${results.length}/∞` : 'X'}`,
      ...rows,
      'brawlzone.net/daily-challenge',
    ].join('\n');
    if (appShare(text)) return;
    void copyText(text).then((done) => {
      if (!done) {
        setError(t('Could not copy. Select the grid and copy it by hand.'));
        return;
      }
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    });
  }

  // Nothing until localStorage has been read, or a solved board flashes as
  // empty on every load.
  if (!ready) {
    return <div className="card h-40 animate-pulse" aria-hidden />;
  }

  return (
    <div className="space-y-4">
      <MysteryCard known={known} guesses={results.length} answer={solved ? (results.at(-1)?.brawler ?? null) : null} />

      {!solved ? (
        <BrawlerPicker picker={picker} used={guessed} busy={busy} first={hints?.className} onPick={(b) => submit(b.slug)} />
      ) : null}

      {error ? <p className="text-sm text-rose-400">{error}</p> : null}

      {!solved && results.length > 0 ? (
        <HintPanel hints={hints} guesses={results.length} />
      ) : null}

      {/* Each guess is two short rows of tiles on a phone, its own labels on
          them: the seven-column table it was had to be scrolled sideways. */}
      {[...results].reverse().map((r, i) => (
        <div key={`${r.brawler.slug}-${results.length - i}`} className="card p-3">
          <p className="mb-2 flex items-center gap-2 text-sm font-black capitalize">
            {r.brawler.imageUrl ? (
              <Image src={r.brawler.imageUrl} alt="" width={32} height={32} className="size-8 rounded-lg bg-surface-2" unoptimized />
            ) : null}
            {r.brawler.name.toLowerCase()}
            <span className="ml-auto text-xs font-bold tabular-nums text-muted">#{results.length - i}</span>
          </p>
          <div className="grid grid-cols-4 gap-1.5 *:last:col-span-2 sm:grid-cols-7 sm:*:last:col-span-1">
            {r.clues.map((c, col) => (
              <ClueTile key={c.key} clue={c} animate={i === 0} delayMs={col * 90} />
            ))}
          </div>
        </div>
      ))}

      {solved ? (
        <div className="card card-glow overflow-hidden">
          <span className="block h-1 w-full bg-emerald-400" />
          <div className="space-y-3 p-5">
            <p className="text-lg font-black">{t('Got it in {length}', { length: results.length })}{' '}{results.length === 1 ? t('guess') : t('guesses', { n: results.length })}.
            </p>
            {/* A countdown rather than "midnight UTC": one is a fact you have
                to convert, the other is an invitation with a number on it. */}
            <p className="text-sm text-muted">
              {countdown ? (
                <>{t('Next brawler in')}{' '}
                  <span className="font-bold tabular-nums text-foreground">{countdown}</span>
                </>
              ) : (
                t('A new brawler at midnight UTC.')
              )}
            </p>

            <button
              type="button"
              onClick={onShare ?? share}
              className="btn-game bg-brand hover:bg-brand-strong px-4 py-2 text-sm text-[#0b0f1d]"
            >
              {copied ? t('Copied') : onShare ? t('Share your results') : t('Copy result')}
            </button>

            {yesterday ? (
              <p className="flex items-center gap-2 pt-1 text-xs text-muted">{t('Yesterday was')}{yesterday.imageUrl ? (
                  <Image
                    src={yesterday.imageUrl}
                    alt=""
                    width={24}
                    height={24}
                    className="size-6 rounded bg-surface-2"
                    unoptimized
                  />
                ) : null}
                <span className="font-semibold capitalize text-foreground">
                  {yesterday.name.toLowerCase()}
                </span>
              </p>
            ) : null}
          </div>
        </div>
      ) : null}

      {stats ? (
        <StatsPanel
          stats={stats}
          today={date}
          todayGuesses={solved ? results.length : null}
        />
      ) : null}
    </div>
  );
}
