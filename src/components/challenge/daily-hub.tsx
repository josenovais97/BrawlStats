'use client';

import Image from 'next/image';
import { useCallback, useEffect, useRef, useState } from 'react';

import { ChallengeBoard } from '@/components/challenge/challenge-board';
import { GiveawayTicket } from '@/components/challenge/giveaway-ticket';
import { PictureBoard, type PictureMode, type PictureSaved, TRIES, loadPicture } from '@/components/challenge/picture-board';
import { useT } from '@/components/i18n/use-t';
import { Confetti } from '@/components/ui/confetti';
import type { PickerEntry } from '@/lib/brawldle-data';
import {
  EMPTY_PLAY,
  type PlayRecord,
  currentPlayStreak,
  formatCountdown,
  msUntilReset,
  recordPlay,
} from '@/lib/brawldle-stats';
import { type DayTally, TALLY_MIN_PLAYERS } from '@/lib/brawldle-tally';

/**
 * Three puzzles a day (2026-10-22): the classic clue board, Shadow and Zoom.
 *
 * One puzzle was over in a minute and gave nobody a reason to stay; three make
 * a short daily habit, and one share card for all three is what gets posted in
 * a group chat. Each board keeps its own state in this browser; the hub only
 * reads where each one stands, for the tabs and the share card.
 *
 * It also reports each finished puzzle to /api/brawldle/tally (2026-10-23) and
 * shows how everybody else did, so "solved in 3" becomes "solved in 3, when
 * only 38% got it at all".
 */

type Mode = 'classic' | PictureMode;

interface Status {
  done: boolean;
  solved: boolean;
  guesses: number;
}

const NONE: Status = { done: false, solved: false, guesses: 0 };

/**
 * Inside the Bubble app (2026-12-02, /daily-challenge/app): each finished
 * puzzle goes to the app, which sends it on for the squad feed. A no-op in a
 * browser, where `BrawlZoneTab` does not exist.
 */
function tellApp(mode: Mode, status: Status, date: string) {
  const bridge = (window as { BrawlZoneTab?: { solved?: (m: string, s: boolean, g: number, d: string) => void } }).BrawlZoneTab;
  if (status.done && status.guesses > 0) bridge?.solved?.(mode, status.solved, status.guesses, date);
}
const MODES: { key: Mode; icon: string; label: string }[] = [
  { key: 'classic', icon: '🧩', label: 'Classic' },
  { key: 'shadow', icon: '👤', label: 'Shadow' },
  { key: 'zoom', icon: '🔍', label: 'Zoom' },
];
const PLAY_KEY = 'brawlzone-daily-played';

function loadPlay(): PlayRecord {
  try {
    return { ...EMPTY_PLAY, ...(JSON.parse(localStorage.getItem(PLAY_KEY) ?? '{}') as Partial<PlayRecord>) };
  } catch {
    return EMPTY_PLAY;
  }
}

interface Card {
  name: string;
  imageUrl: string | null;
}

/** The first daily puzzle went up on 2026-10-02: that is #1. */
const FIRST_DAY = Date.UTC(2026, 9, 1);

function classicStatus(date: string): Status {
  try {
    const s = JSON.parse(localStorage.getItem('brawlzone-daily') ?? 'null') as { date: string; results: unknown[]; solved: boolean } | null;
    if (s?.date !== date) return NONE;
    return { done: s.solved, solved: s.solved, guesses: s.results.length };
  } catch {
    return NONE;
  }
}

function pictureStatus(saved: PictureSaved | null): Status {
  if (!saved) return NONE;
  const misses = saved.guesses.filter((g) => !g.correct).length;
  return { done: saved.solved || misses >= TRIES, solved: saved.solved, guesses: saved.guesses.length };
}

export function DailyHub({ date: renderedDate, picker }: { date: string; picker: PickerEntry[] }) {
  const t = useT();
  /*
   * Today's date as the server sees it (2026-12-09, owner: "daily challenge is
   * kinda buggy"). The page is cached for an hour, so after midnight UTC it
   * could still carry yesterday's date while /api/brawldle/guess already
   * checked against today's answer: today's guesses went into yesterday's
   * saved board, a finished day showed no new puzzle, and the app was told
   * about the wrong day. The tally API answers with the server's date; it is
   * read on load, whenever the page comes back into view (the app keeps it
   * open for half an hour) and when the clock passes midnight UTC.
   */
  const [date, setDate] = useState(renderedDate);
  const [mode, setMode] = useState<Mode>('classic');
  const [status, setStatus] = useState<Record<Mode, Status> | null>(null);
  const [burst, setBurst] = useState(0);
  const [copied, setCopied] = useState(false);
  const [countdown, setCountdown] = useState<string | null>(null);
  const [tally, setTally] = useState<DayTally | null>(null);
  const [play, setPlay] = useState<PlayRecord | null>(null);
  const [yesterday, setYesterday] = useState<Record<Mode, Card | null> | null>(null);

  // The streak and yesterday's answers (2026-10-23): a reason to come back
  // tomorrow, and the answer to the puzzle someone lost last night.
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- one-shot read of browser storage
    setPlay(loadPlay());
    fetch('/api/brawldle/yesterday')
      .then((r) => (r.ok ? r.json() : null))
      .then((d: { brawler: Card | null; shadow?: Card | null; zoom?: Card | null } | null) => {
        if (d) setYesterday({ classic: d.brawler, shadow: d.shadow ?? null, zoom: d.zoom ?? null });
      })
      .catch(() => {});
  }, []);

  const loadTally = useCallback(() => {
    fetch('/api/brawldle/tally', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then((d: { date: string; tally: DayTally } | null) => {
        if (!d || !/^\d{4}-\d{2}-\d{2}$/.test(d.date)) return;
        if (d.date !== date) {
          setTally(null);
          setDate(d.date);
        } else setTally(d.tally);
      })
      .catch(() => {});
  }, [date]);
  useEffect(loadTally, [loadTally]);
  const syncDay = useRef(loadTally);
  useEffect(() => {
    syncDay.current = loadTally;
  }, [loadTally]);
  useEffect(() => {
    const back = () => {
      if (document.visibilityState === 'visible') syncDay.current();
    };
    document.addEventListener('visibilitychange', back);
    window.addEventListener('focus', back);
    return () => {
      document.removeEventListener('visibilitychange', back);
      window.removeEventListener('focus', back);
    };
  }, []);

  useEffect(() => {
    const read = {
      classic: classicStatus(date),
      shadow: pictureStatus(loadPicture('shadow', date)),
      zoom: pictureStatus(loadPicture('zoom', date)),
    };
    // eslint-disable-next-line react-hooks/set-state-in-effect -- one-shot read of browser storage
    setStatus(read);
    // The app again, in case a send failed last time (it ignores repeats).
    for (const m of MODES) tellApp(m.key, read[m.key], date);
    // Open on the first puzzle not finished yet, so a returning player lands
    // where they left off.
    const next = MODES.find((m) => !read[m.key].done);
    if (next) setMode(next.key);
  }, [date]);

  useEffect(() => {
    let day = new Date().toISOString().slice(0, 10);
    const tick = () => {
      setCountdown(formatCountdown(msUntilReset(new Date())));
      // Past midnight UTC with the page open: tomorrow's puzzles, a few seconds in.
      const now = new Date().toISOString().slice(0, 10);
      if (now !== day) {
        day = now;
        setTimeout(() => syncDay.current(), 5000);
      }
    };
    tick();
    const id = setInterval(tick, 1000);
    return () => clearInterval(id);
  }, []);

  // Read through a ref so `update` stays stable for the boards' callbacks.
  const current = useRef(status);
  useEffect(() => {
    current.current = status;
  }, [status]);
  const update = useCallback((key: Mode, next: Status) => {
    const before = current.current?.[key] ?? NONE;
    if (next.solved && !before.solved) setBurst((n) => n + 1);
    // Counted once, on the guess that finishes the puzzle; a reload reads the
    // finished board from storage and never comes through here.
    if (next.done && !before.done) {
      tellApp(key, next, date);
      const played = recordPlay(loadPlay(), date);
      try {
        localStorage.setItem(PLAY_KEY, JSON.stringify(played));
      } catch {
        /* Private window: the streak just is not kept. */
      }
      setPlay(played);
      fetch('/api/brawldle/tally', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ mode: key, solved: next.solved, guesses: next.guesses }),
      })
        .then(loadTally, () => {});
    }
    setStatus((prev) => ({ ...(prev ?? { classic: NONE, shadow: NONE, zoom: NONE }), [key]: next }));
  }, [loadTally, date]);

  const number = Math.floor((Date.parse(`${date}T00:00:00Z`) - FIRST_DAY) / 86_400_000);
  const finished = status ? MODES.filter((m) => status[m.key].done).length : 0;
  const streak = play ? currentPlayStreak(play, date) : 0;
  const playedToday = play?.last === date;
  const crowd = tally?.[mode];
  const crowdLabel = MODES.find((m) => m.key === mode)?.label ?? '';

  function shareText() {
    const line = (m: (typeof MODES)[number]) => {
      const s = status?.[m.key] ?? NONE;
      if (!s.done) return `${m.icon} ${t(m.label)}: —`;
      if (m.key === 'classic') return `${m.icon} ${t(m.label)}: ${s.guesses} ${s.guesses === 1 ? t('guess') : t('guesses', { n: s.guesses })}`;
      const misses = s.solved ? s.guesses - 1 : TRIES;
      const squares = '🟥'.repeat(misses) + (s.solved ? '🟩' : '');
      return `${m.icon} ${t(m.label)}: ${s.solved ? `${s.guesses}/${TRIES}` : `X/${TRIES}`} ${squares}`;
    };
    return [`BrawlZone Daily #${number} 🎯`, ...MODES.map(line), 'brawlzone.net/daily-challenge'].join('\n');
  }

  async function share() {
    const text = shareText();
    // The phone's own share sheet first: that is WhatsApp, in one tap.
    if (typeof navigator !== 'undefined' && navigator.share && /Mobi|Android/i.test(navigator.userAgent)) {
      try {
        await navigator.share({ text });
        return;
      } catch {
        /* Dismissed: fall through to the clipboard. */
      }
    }
    navigator.clipboard?.writeText(text).then(
      () => {
        setCopied(true);
        setTimeout(() => setCopied(false), 2000);
      },
      () => {},
    );
  }

  return (
    <div className="space-y-4">
      <Confetti burst={burst} />

      {streak >= 2 ? (
        <div className="card flex items-center justify-center gap-2 px-4 py-2 text-sm">
          <span className="text-xl leading-none">🔥</span>
          <span className="font-black">{t('{n}-day streak', { n: streak })}</span>
          {!playedToday ? <span className="text-muted">· {t('finish one puzzle today to keep it')}</span> : null}
        </div>
      ) : null}

      <div className="grid grid-cols-3 gap-2" role="tablist">
        {MODES.map((m) => {
          const s = status?.[m.key] ?? NONE;
          const active = mode === m.key;
          return (
            <button
              key={m.key}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setMode(m.key)}
              className={`card flex flex-col items-center gap-1 px-2 py-3 transition-transform ${
                active ? 'scale-[1.03] border-brand ring-2 ring-brand/40' : 'opacity-80 hover:opacity-100'
              }`}
            >
              <span className="text-2xl leading-none">{m.icon}</span>
              <span className="text-sm font-black">{t(m.label)}</span>
              <span className={`text-[11px] font-semibold ${s.solved ? 'text-emerald-300' : s.done ? 'text-rose-300' : 'text-muted'}`}>
                {s.solved ? `✓ ${s.guesses}` : s.done ? '✗' : s.guesses > 0 ? t('playing') : t('new')}
              </span>
            </button>
          );
        })}
      </div>

      {crowd && crowd.players >= TALLY_MIN_PLAYERS ? (
        <p className="animate-picture-in text-center text-sm text-muted">
          {mode === 'classic' ? (
            <>
              👥 {t('{n} players solved today’s Classic', { n: crowd.solved })}
              {crowd.average !== null ? <> · {t('average {n} guesses', { n: crowd.average })}</> : null}
            </>
          ) : (
            <>
              👥{' '}
              {t('{pct}% of players solved today’s {mode}', {
                pct: Math.round((crowd.solved / crowd.players) * 100),
                mode: t(crowdLabel),
              })}
              {status?.[mode]?.done && crowd.average !== null ? <> · {t('average {n} guesses', { n: crowd.average })}</> : null}
            </>
          )}
        </p>
      ) : null}

      <div className={mode === 'classic' ? '' : 'hidden'}>
        <ChallengeBoard
          date={date}
          picker={picker}
          onChange={(s) => update('classic', { done: s.solved, solved: s.solved, guesses: s.guesses })}
          onShare={share}
        />
      </div>
      {(['shadow', 'zoom'] as const).map((m) => (
        <div key={m} className={mode === m ? '' : 'hidden'}>
          <PictureBoard mode={m} date={date} picker={picker} onChange={(saved) => update(m, pictureStatus(saved))} />
        </div>
      ))}

      {finished > 0 ? (
        <div className="card flex flex-wrap items-center justify-between gap-3 p-4">
          <div>
            <p className="text-sm font-black">
              {finished === 3 ? t('All three done!') : t('{n} of 3 done', { n: finished })}
            </p>
            <p className="text-xs text-muted">
              {t('New puzzles in')} <span className="font-bold tabular-nums text-foreground">{countdown ?? '—'}</span>
            </p>
          </div>
          <button
            type="button"
            onClick={share}
            className="btn-game bg-brand hover:bg-brand-strong px-4 py-2 text-sm text-[#0b0f1d]"
          >
            {copied ? t('Copied') : t('Share your results')}
          </button>
        </div>
      ) : null}

      <GiveawayTicket date={date} finished={finished > 0} />

      {yesterday && MODES.some((m) => yesterday[m.key]) ? (
        <div className="card flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 text-xs text-muted">
          <span className="font-semibold text-foreground">{t('Yesterday’s answers')}</span>
          {MODES.map((m) => {
            const c = yesterday[m.key];
            if (!c) return null;
            return (
              <span key={m.key} className="flex items-center gap-1.5">
                <span>{m.icon}</span>
                {c.imageUrl ? (
                  <Image src={c.imageUrl} alt="" width={20} height={20} className="size-5 rounded bg-surface-2" unoptimized />
                ) : null}
                <span className="font-semibold capitalize text-foreground">{c.name.toLowerCase()}</span>
              </span>
            );
          })}
        </div>
      ) : null}
    </div>
  );
}
