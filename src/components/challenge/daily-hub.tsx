'use client';

import { ChevronDown } from 'lucide-react';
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
import { appShare, copyText } from '@/lib/app-share';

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
/** `art` is the Fan Kit icon on the page; `icon` only goes into the shared text, where a picture cannot. */
const MODES: { key: Mode; icon: string; art: string; label: string }[] = [
  { key: 'classic', icon: '🧩', art: '/icons/daily-classic.png', label: 'Classic' },
  { key: 'shadow', icon: '👤', art: '/icons/daily-shadow.png', label: 'Shadow' },
  { key: 'zoom', icon: '🔍', art: '/icons/daily-zoom.png', label: 'Zoom' },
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
   *
   * The phone's own clock goes first (2026-12-11, owner: "takes a lot to load,
   * and doesn't work"): the cached page is hours old on a quiet day, so every
   * board opened on yesterday's puzzle, asked the server for its pictures and
   * then threw them away for today's. Until the day is known (`day` is null,
   * one frame) the boards are placeholders and ask for nothing.
   */
  const [day, setDate] = useState<string | null>(null);
  const date = day ?? renderedDate;
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- the clock is only right in the browser
    setDate((was) => was ?? new Date().toISOString().slice(0, 10));
  }, []);
  /*
   * Which puzzles are unfolded (2026-12-10, owner: "once you click on the other
   * challenges the others disappear, what's wrong with that?"). They were tabs,
   * one board at a time; now all three are on the page, one under the other,
   * and the buttons on top jump to one. Finished puzzles start folded.
   */
  const [open, setOpen] = useState<Record<Mode, boolean>>({ classic: true, shadow: true, zoom: true });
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
    if (!day) return;
    fetch('/api/brawldle/tally', { cache: 'no-store' })
      .then((r) => (r.ok ? r.json() : null))
      .then((d: { date: string; tally: DayTally } | null) => {
        if (!d || !/^\d{4}-\d{2}-\d{2}$/.test(d.date)) return;
        if (d.date !== day) {
          setTally(null);
          setDate(d.date);
        } else setTally(d.tally);
      })
      .catch(() => {});
  }, [day]);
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
    if (!day) return;
    const read = {
      classic: classicStatus(day),
      shadow: pictureStatus(loadPicture('shadow', day)),
      zoom: pictureStatus(loadPicture('zoom', day)),
    };
    // eslint-disable-next-line react-hooks/set-state-in-effect -- one-shot read of browser storage
    setStatus(read);
    // The app again, in case a send failed last time (it ignores repeats).
    for (const m of MODES) tellApp(m.key, read[m.key], day);
    // Finished ones are folded, so a returning player lands on what is left.
    setOpen({ classic: !read.classic.done, shadow: !read.shadow.done, zoom: !read.zoom.done });
  }, [day]);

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

  function goTo(key: Mode) {
    setOpen((was) => ({ ...was, [key]: true }));
    // After the section has unfolded, or it would scroll to where it was.
    requestAnimationFrame(() => document.getElementById(`daily-${key}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' }));
  }

  /** "62% of players solved today's Zoom", in the puzzle's own header. */
  function crowdLine(m: (typeof MODES)[number]): string | null {
    const crowd = tally?.[m.key];
    if (!crowd || crowd.players < TALLY_MIN_PLAYERS) return null;
    return m.key === 'classic'
      ? t('{n} players solved today’s Classic', { n: crowd.solved })
      : t('{pct}% of players solved today’s {mode}', { pct: Math.round((crowd.solved / crowd.players) * 100), mode: t(m.label) });
  }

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
    // Inside the Bubble app: its own share sheet (the WebView has none).
    if (appShare(text)) return;
    // The phone's own share sheet first: that is WhatsApp, in one tap.
    if (typeof navigator !== 'undefined' && navigator.share && /Mobi|Android/i.test(navigator.userAgent)) {
      try {
        await navigator.share({ text });
        return;
      } catch {
        /* Dismissed: fall through to the clipboard. */
      }
    }
    void copyText(text).then((done) => {
      if (!done) return;
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    });
  }

  return (
    <div className="space-y-4">
      <Confetti burst={burst} />

      {streak >= 2 ? (
        <div className="card flex items-center justify-center gap-2 px-4 py-2 text-sm">
          <Image src="/icons/streak.png" alt="" width={24} height={24} className="size-6" unoptimized />
          <span className="font-black">{t('{n}-day streak', { n: streak })}</span>
          {!playedToday ? <span className="text-muted">· {t('finish one puzzle today to keep it')}</span> : null}
        </div>
      ) : null}

      <div className="grid grid-cols-3 gap-2">
        {MODES.map((m) => {
          const s = status?.[m.key] ?? NONE;
          return (
            <button
              key={m.key}
              type="button"
              onClick={() => goTo(m.key)}
              className={`card flex flex-col items-center gap-1 px-2 py-2.5 ${s.solved ? 'border-emerald-400/60' : s.done ? 'border-rose-400/50' : ''}`}
            >
              <Image src={m.art} alt="" width={36} height={36} className={`size-9 ${s.done ? 'opacity-60' : ''}`} unoptimized />
              <span className="text-sm font-black leading-tight">{t(m.label)}</span>
              <span className={`text-[11px] font-semibold leading-tight ${s.solved ? 'text-emerald-300' : s.done ? 'text-rose-300' : 'text-muted'}`}>
                {s.solved ? `✓ ${s.guesses}` : s.done ? '✗' : s.guesses > 0 ? t('playing') : t('new')}
              </span>
            </button>
          );
        })}
      </div>

      {MODES.map((m) => {
        const s = status?.[m.key] ?? NONE;
        const crowd = crowdLine(m);
        return (
          <section key={m.key} id={`daily-${m.key}`} className="scroll-mt-20 space-y-3">
            <button
              type="button"
              aria-expanded={open[m.key]}
              onClick={() => setOpen((was) => ({ ...was, [m.key]: !was[m.key] }))}
              className="flex w-full items-center gap-2.5 text-left"
            >
              <Image src={m.art} alt="" width={32} height={32} className="size-8 shrink-0" unoptimized />
              <span className="min-w-0 flex-1">
                <span className="label-game block text-lg leading-tight">{t(m.label)}</span>
                {crowd ? <span className="block text-xs text-muted">{crowd}</span> : null}
              </span>
              {s.done ? (
                <span className={`text-sm font-black ${s.solved ? 'text-emerald-300' : 'text-rose-300'}`}>{s.solved ? `✓ ${s.guesses}` : '✗'}</span>
              ) : null}
              <ChevronDown aria-hidden className={`size-5 shrink-0 text-muted transition-transform ${open[m.key] ? 'rotate-180' : ''}`} />
            </button>
            {/* Folded, not unmounted: a board keeps what it has on screen. */}
            <div className={open[m.key] ? '' : 'hidden'}>
              {!day ? (
                <div className="card h-96 animate-pulse" aria-hidden />
              ) : m.key === 'classic' ? (
                <ChallengeBoard
                  key={day}
                  date={date}
                  picker={picker}
                  onChange={(st) => update('classic', { done: st.solved, solved: st.solved, guesses: st.guesses })}
                  onShare={share}
                />
              ) : (
                <PictureBoard
                  key={day}
                  mode={m.key}
                  date={date}
                  picker={picker}
                  onChange={(saved) => update(m.key, pictureStatus(saved))}
                />
              )}
            </div>
          </section>
        );
      })}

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
                <Image src={m.art} alt="" width={18} height={18} className="size-[18px]" unoptimized />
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
