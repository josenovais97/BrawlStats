'use client';

import { useEffect, useRef, useState } from 'react';

/**
 * The app's own bar as the panel's header (app 2.0, 2026-12-15).
 *
 * The panel is ~340 dp tall with the phone on its side, and two rows said the
 * same thing: the app's bar (the bubble's icon, "BrawlZone", close) and the
 * page's (the same icon, the player's name, Ask, more). From 2.0 the app draws
 * one bar with all of it and opens the page with `hd=1`; the page leaves its
 * row out, tells the app what to write, and answers the bar's taps. An older
 * app never sends `hd`, and nothing changes there.
 */

/** A piece of the bar's second line, and how it is coloured. */
export type BarPart = readonly [text: string, tone?: 'win' | 'loss' | 'strong' | 'gold'];

type Bridge = { head?: (json: string) => void };
type Hooks = { __bzCard?: () => void; __bzMore?: () => void };

export function readHostBar(hash: string): boolean {
  return new URLSearchParams(hash.replace(/^#/, '')).get('hd') === '1';
}

export function useHostBar({
  name,
  line,
  over,
  labels,
  onCard,
  onMore,
}: {
  /** The player, or the one line that says there is none. */
  name: string;
  line: readonly BarPart[];
  /** A full-panel page (review, Ask, history) is up: the bar keeps only its close. */
  over: boolean;
  /** What a screen reader says for the bar's buttons, in the panel's language. */
  labels: { ask: string; more: string; close: string };
  onCard: () => void;
  onMore: () => void;
}): boolean {
  const [hosted, setHosted] = useState(false);
  useEffect(() => {
    const on = readHostBar(window.location.hash);
    // The app marks the page before it paints; here as well, for an app that was late.
    if (on) document.documentElement.dataset.hd = '1';
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setHosted(on);
  }, []);

  const json = JSON.stringify({ name, line, over, labels });
  useEffect(() => {
    if (!hosted) return;
    try {
      (window as unknown as { BrawlZoneApp?: Bridge }).BrawlZoneApp?.head?.(json);
    } catch {
      // The bar keeps what it last said.
    }
  }, [hosted, json]);

  const taps = useRef({ onCard, onMore });
  useEffect(() => {
    taps.current = { onCard, onMore };
  });
  useEffect(() => {
    if (!hosted) return;
    const w = window as unknown as Hooks;
    w.__bzCard = () => taps.current.onCard();
    w.__bzMore = () => taps.current.onMore();
    return () => {
      delete w.__bzCard;
      delete w.__bzMore;
    };
  }, [hosted]);

  return hosted;
}
