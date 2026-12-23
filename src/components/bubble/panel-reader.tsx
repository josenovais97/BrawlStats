'use client';

import { useCallback, useEffect, useRef, useState } from 'react';

import { usePanelI18n } from '@/components/bubble/panel-i18n';
import { parsePayload, type ReaderInfo, type ReaderPayload } from '@/lib/draft-reader';

/**
 * The Bubble draft reader in the panel (app 2.4): the switch, what it is
 * doing, and the line to the app (BrawlZoneApp.reader*). Outside the app, or
 * in an app without the reader, none of this shows.
 */

interface ReaderBridge {
  readerInfo?: () => string;
  readerSet?: (on: boolean) => void;
  readerAsk?: () => void;
  readerReady?: () => void;
  readerNow?: () => void;
  readerUnlock?: () => void;
  readerRoster?: (json: string) => void;
  readerMaps?: (json: string) => void;
  readerLearn?: (draft: number, kind: string, index: number, id: number) => void;
  readerPlate?: (draft: number, mode: string, map: string) => void;
  /** App 2.5: the rank this page answers for. */
  readerRank?: (slug: string) => void;
}

type ReaderWindow = Window & { BrawlZoneApp?: ReaderBridge; __bzReader?: (p: unknown) => void };

function bridge(): ReaderBridge | null {
  if (typeof window === 'undefined') return null;
  const app = (window as ReaderWindow).BrawlZoneApp;
  return app && typeof app.readerInfo === 'function' ? app : null;
}

function readInfo(): ReaderInfo | null {
  try {
    const raw = bridge()?.readerInfo?.();
    return raw ? (JSON.parse(raw) as ReaderInfo) : null;
  } catch {
    return null;
  }
}

export interface DraftReaderHandle {
  info: ReaderInfo | null;
  /** The status now: the last payload's, else the info's. */
  status: string | null;
  payload: ReaderPayload | null;
  setOn: (on: boolean) => void;
  ask: () => void;
  now: () => void;
  unlock: () => void;
  learn: (draft: number, kind: 'bans' | 'allies' | 'enemies', index: number, id: number) => void;
  plate: (draft: number, mode: string, map: string) => void;
  rank: (slug: string | null) => void;
}

/**
 * The reader's line to the page. `onPayload` runs for every reading, in the
 * order the app sent them (an event, not an effect, so the board can be
 * merged against its own latest state).
 */
/** The Ranked maps by mode, as the reader matches the plate's map name against them. */
export interface ReaderMaps {
  mode: string;
  maps: string[];
}

export function useDraftReader(
  rosterIds: number[],
  onPayload: (p: ReaderPayload) => void,
  maps: ReaderMaps[] = [],
): DraftReaderHandle {
  const [info, setInfo] = useState<ReaderInfo | null>(null);
  const [payload, setPayload] = useState<ReaderPayload | null>(null);
  const handler = useRef(onPayload);
  useEffect(() => {
    handler.current = onPayload;
  }, [onPayload]);
  const lastSeq = useRef(-1);

  useEffect(() => {
    const app = bridge();
    if (!app) return;
    // The bridge is only there in the app, so this can only be known after mount.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setInfo(readInfo());
    const w = window as ReaderWindow;
    w.__bzReader = (raw: unknown) => {
      const p = parsePayload(raw);
      if (!p) return;
      // A payload from before one already applied (the app sends the board on
      // every change and again when asked) changes nothing.
      if (p.seq !== 0 && p.seq <= lastSeq.current) return;
      lastSeq.current = p.seq;
      setPayload(p);
      handler.current(p);
    };
    try {
      app.readerReady?.();
    } catch {
      // An app between versions: the reader simply stays quiet.
    }
    return () => {
      delete w.__bzReader;
    };
  }, []);

  // Brawlers the page knows, for one newer than the app's own list.
  const rosterKey = rosterIds.join(',');
  useEffect(() => {
    if (!rosterKey) return;
    try {
      bridge()?.readerRoster?.(`[${rosterKey}]`);
    } catch {
      // ignored
    }
  }, [rosterKey]);

  // The map names, so the reader can tell the map from the plate.
  const mapsKey = JSON.stringify(maps);
  useEffect(() => {
    if (maps.length === 0) return;
    try {
      bridge()?.readerMaps?.(mapsKey);
    } catch {
      // ignored
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [mapsKey]);

  const call = useCallback((fn: (b: ReaderBridge) => void) => {
    const b = bridge();
    if (!b) return;
    try {
      fn(b);
    } catch {
      // ignored
    }
    // The switch's own state comes back with the next payload; the info now.
    setTimeout(() => setInfo(readInfo()), 300);
  }, []);

  const rank = useCallback((slug: string | null) => {
    try {
      bridge()?.readerRank?.(slug ?? 'all');
    } catch {
      // ignored
    }
  }, []);

  return {
    info,
    rank,
    status: payload?.status ?? info?.status ?? null,
    payload,
    setOn: (on) => call((b) => b.readerSet?.(on)),
    ask: () => call((b) => b.readerAsk?.()),
    now: () => call((b) => b.readerNow?.()),
    unlock: () => call((b) => b.readerUnlock?.()),
    learn: (draft, kind, index, id) => call((b) => b.readerLearn?.(draft, kind, index, id)),
    plate: (draft, mode, map) => call((b) => b.readerPlate?.(draft, mode, map)),
  };
}

/** One line over the board: what the reader is doing, and the one thing to tap. */
export function ReaderBar({ reader }: { reader: DraftReaderHandle }) {
  const { t } = usePanelI18n();
  const { info, payload } = reader;
  if (!info || !info.supported) return null;
  const status = reader.status ?? 'off';

  const dot = (live: boolean) => (
    <span
      aria-hidden
      className={`inline-block size-2 shrink-0 rounded-full ${live ? 'bg-victory motion-safe:animate-pulse' : 'bg-muted/50'}`}
    />
  );
  const button = (label: string, onClick: () => void, on = false) => (
    <button type="button" onClick={onClick} className={`${on ? 'bz-chip-on' : 'bz-chip'} ms-auto shrink-0 px-2 py-0.5`}>
      {label}
    </button>
  );

  let line: string;
  let action: React.ReactNode = null;
  let live = false;
  if (!info.allowed || status === 'locked') {
    line = t('reader.locked');
    action = button(t('reader.unlock'), reader.unlock, true);
  } else if (status === 'off') {
    line = t('reader.offLine');
    action = button(t('reader.turnOn'), () => reader.setOn(true), true);
  } else if (status === 'consent') {
    line = t('reader.consent');
  } else if (status === 'stopped') {
    line = t('reader.stopped');
    action = button(t('reader.start'), reader.ask, true);
  } else if (status === 'preparing') {
    line = t('reader.preparing', { n: payload?.progress ?? info.progress ?? 0 });
    live = true;
  } else if (status === 'draft') {
    live = true;
    if (payload?.covered && !payload.app) {
      line = t('reader.covered');
      action = button(t('reader.now'), reader.now);
    } else {
      line = t('reader.reading');
      action = button(t('reader.turnOff'), () => reader.setOn(false));
    }
  } else {
    live = true;
    line = t('reader.waiting');
    action = button(t('reader.turnOff'), () => reader.setOn(false));
  }

  return (
    <div className="flex items-center gap-1.5 px-1 pb-1 text-[11px]" role="status">
      {dot(live)}
      <span className="font-bold text-accent-2">{t('reader.title')}</span>
      {/* 2.4 ships it as a beta for Supporters (owner, 2026-12-21). */}
      <span className="rounded bg-accent-2/15 px-1 text-[9px] font-bold uppercase leading-4 text-accent-2">Beta</span>
      <span className="min-w-0 truncate text-muted">· {line}</span>
      {action}
    </div>
  );
}
