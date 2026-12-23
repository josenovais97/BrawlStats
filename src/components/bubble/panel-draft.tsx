'use client';

import { BalanceDot } from '@/components/bubble/panel-balance';
import { ShieldCheck } from 'lucide-react';
import Image from 'next/image';
import { useBans } from '@/components/bubble/bans-data';
import { panelBracket } from '@/components/bubble/bracket-data';
import { useBubbleAccount } from '@/components/bubble/use-bubble-account';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';

import { recall, remember, STORED_MAP, STORED_MODE, useModeLabel } from '@/components/bubble/panel-chips';
import { sitePrefix } from '@/components/bubble/panel-counters';
import { usePanelI18n } from '@/components/bubble/panel-i18n';
import type { UiKey } from '@/lib/bubble-ui-en';
import { appQuest, panelTrack } from '@/lib/panel-telemetry';
import { slugify } from '@/lib/slugs';
import type { PanelMap, PanelMode } from '@/components/bubble/panel-tiers';
import { bestOnMap, useMyStats } from '@/components/bubble/panel-mine';
import { ReaderBar, useDraftReader } from '@/components/bubble/panel-reader';
import { correctedSlot, mergeReading, type Board, type ReaderPayload, type ReadPart } from '@/lib/draft-reader';

/**
 * The draft board, at overlay scale.
 *
 * The meta tab answers "who is strong here". This answers the question that
 * actually gets asked with eight seconds on the clock: *given the bans, given
 * what my team already took and what theirs did, what is left that is good?*
 *
 * Three constraints shaped every decision below.
 *
 * It has to fit. A landscape panel is ~460x375dp, so the board is three strips
 * of small portraits rather than the site's roomy slots, and the suggestion
 * list starts before the fold.
 *
 * It has to be fast. Selection is local; only the scoring is a request, and
 * that request is debounced so tapping through three enemies is one call and
 * not three.
 *
 * It has to be forgiving. Every slot clears on a tap, because the common
 * mistake mid-draft is picking the wrong portrait from a grid of ninety at
 * speed, and an undo that needs a menu is an undo nobody uses.
 */

export interface DraftBrawler {
  brawlerId: number;
  brawlerName: string;
  imageUrl: string;
  /** The game's class in English (BrawlAPI), for the Builds filter (2026-12-09). */
  cls?: string;
}

/** A roster entry with its name in the panel's language. */
type LocalBrawler = DraftBrawler & { localName: string };

interface Suggestion {
  brawlerId: number;
  brawlerName: string;
  mapScore: number;
  battles: number;
  counterEdge: number | null;
  allyEdge: number | null;
  total: number;
}

/** A safe first pick: strong on the map, and its worst answer there. See getSafePicks. */
interface SafePick {
  brawlerId: number;
  brawlerName: string;
  mapScore: number;
  safety: number;
  worst: { brawlerId: number; brawlerName: string; edge: number } | null;
}

type Slot = 'bans' | 'allies' | 'enemies';

/** What a Ranked draft actually allows, so the strips cannot overfill. */
const LIMITS: Record<Slot, number> = { bans: 6, allies: 2, enemies: 3 };


/** For the picker's placeholder, where there is room for the real words. */
const LONG: Record<Slot, UiKey> = {
  bans: 'draft.addBans',
  allies: 'draft.addAllies',
  enemies: 'draft.addEnemies',
};

/**
 * Below this, a map figure is mostly the prior rather than the map.
 *
 * Matches MIN_SAMPLE_FOR_MAP_FORM on the site, so the two do not disagree
 * about what counts as thin.
 */
const THIN_SAMPLE = 30;

const STORED_DRAFT = 'brawlzone.bubble.draft';

/**
 * How long a half-finished draft is worth restoring.
 *
 * Every tap on the bubble builds a fresh WebView, so without this the board
 * emptied every time the panel closed — check a pick, glance at the game, come
 * back, and the six bans you just entered are gone. That is the single worst
 * thing an overlay can do, because closing it is the normal way to use it.
 *
 * Half an hour rather than forever: a draft from yesterday restored under
 * today's match is worse than an empty board, and matches do not last thirty
 * minutes.
 */
const DRAFT_TTL_MS = 30 * 60 * 1000;

/** Suggestions listed under the board. */
const LISTED = 14;

export function PanelDraft({
  modes,
  roster,
}: {
  modes: PanelMode[];
  roster: DraftBrawler[];
}) {
  const withMaps = useMemo(() => modes.filter((m) => m.maps.length > 0), [modes]);
  const [mode, setMode] = useState<string | null>(null);
  const [map, setMap] = useState<PanelMap | null>(null);

  const [picked, setPicked] = useState<Record<Slot, number[]>>({
    bans: [],
    allies: [],
    enemies: [],
  });

  // The player's own Ranked rank, when their tag is set: the rank the draft
  // answers for unless one was chosen on the Meta tab (see panelBracket).
  const account = useBubbleAccount();
  const ownRank = account.rankName;
  const [picking, setPicking] = useState<Slot | null>(null);
  // The enemy whose counters are open, if any.
  const [inspect, setInspect] = useState<number | null>(null);
  const [changing, setChanging] = useState(false);
  // As on the other tabs: a chosen mode hides the rest behind a Change.
  const [pickingMode, setPickingMode] = useState(false);
  const [query, setQuery] = useState('');
  const [picks, setPicks] = useState<Suggestion[] | null>(null);
  const [safe, setSafe] = useState<SafePick[]>([]);
  const [loading, setLoading] = useState(false);
  // 1.43: the pick being tried (tap a suggestion), and the draft's live chance.
  const [mine, setMine] = useState<number | null>(null);
  const [chance, setChance] = useState<number | null>(null);

  const { t, name, lang } = usePanelI18n();
  const modeName = useModeLabel();

  /* The roster in the reader's language: names as the game shows them, in
     that language's alphabetical order. */
  const localRoster = useMemo(
    () =>
      roster
        .map((b) => ({ ...b, localName: name(b.brawlerName) }))
        .sort((a, b) => a.localName.localeCompare(b.localName, lang)),
    [roster, name, lang],
  );

  const byId = useMemo(
    () => new Map(localRoster.map((b) => [b.brawlerId, b])),
    [localRoster],
  );

  const currentMode = withMaps.find((m) => m.key === mode) ?? null;

  /*
   * The draft reader (app 2.4): the board fills itself in from the screen.
   * What the reader put there is replaced by its next reading; what the
   * player entered stays, and what they took off is not put back.
   */
  const boardRef = useRef<Board>({ bans: [], allies: [], enemies: [], mine: null });
  const partRef = useRef<ReadPart | null>(null);
  const rejectedRef = useRef<Set<number>>(new Set());
  useEffect(() => {
    boardRef.current = { ...picked, mine };
  }, [picked, mine]);
  const onReading = useCallback(
    (p: ReaderPayload) => {
      if (p.status !== 'draft' && p.status !== 'waiting') return;
      const { board, part, reset } = mergeReading(boardRef.current, partRef.current, p, rejectedRef.current);
      if (reset) rejectedRef.current = new Set();
      partRef.current = part;
      boardRef.current = board;
      const same = (a: number[], b: number[]) => a.length === b.length && a.every((x, i) => x === b[i]);
      setPicked((prev) =>
        same(prev.bans, board.bans) && same(prev.allies, board.allies) && same(prev.enemies, board.enemies)
          ? prev
          : { bans: board.bans, allies: board.allies, enemies: board.enemies },
      );
      setMine(board.mine);
      if (reset) {
        setPicking(null);
        setInspect(null);
      }
      // The mode shows by the plate's colour before the map does (2.5), and in
      // games whose map names the reader cannot tell: its maps are one tap away.
      if (p.status === 'draft' && p.mode && !p.map && withMaps.some((m) => m.key === p.mode)) {
        setMode(p.mode);
        setMap((prev) => (prev && prev.mode !== p.mode ? null : prev));
      }
      // The map the reader saw on the plate (or one the player named for this plate before).
      if (p.status === 'draft' && p.map) {
        for (const m of withMaps) {
          const found = m.maps.find((x) => x.mapName === p.map);
          if (!found) continue;
          setMode(m.key);
          setMap((prev) => (prev?.mapName === found.mapName ? prev : found));
          setChanging(false);
          setPickingMode(false);
          break;
        }
      }
    },
    [withMaps],
  );
  const rosterIds = useMemo(() => roster.map((b) => b.brawlerId), [roster]);
  const readerMaps = useMemo(
    () =>
      withMaps.flatMap((m) => (m.key ? [{ mode: m.key, maps: m.maps.map((x) => x.mapName) }] : [])),
    [withMaps],
  );
  const reader = useDraftReader(rosterIds, onReading, readerMaps);
  const reading = reader.status === 'draft' && reader.payload !== null;
  // The strip in the game (2.5) answers for the same rank as this tab.
  const { rank: tellRank } = reader;
  useEffect(() => tellRank(panelBracket(ownRank)), [tellRank, ownRank]);

  /* The draft in progress, so closing the bubble does not empty the board. */
  useEffect(() => {
    /*
     * No draft in progress: open on the map chosen on any tab. The Meta and
     * Team comp tabs keep the same mode and map, and the draft is on that map.
     */
    const fallBack = () => {
      const shared = recall();
      if (!shared.map) return;
      for (const m of withMaps) {
        const found = m.maps.find((x) => x.mapName === shared.map);
        if (!found) continue;
        setMode(m.key);
        setMap(found);
        return;
      }
    };

    try {
      const raw = window.localStorage.getItem(STORED_DRAFT);
      if (!raw) {
        fallBack();
        return;
      }
      const saved = JSON.parse(raw) as {
        map?: string;
        at?: number;
        bans?: number[];
        allies?: number[];
        enemies?: number[];
        mine?: number | null;
        rp?: ReadPart | null;
      };
      if (!saved.map || Date.now() - (saved.at ?? 0) > DRAFT_TTL_MS) {
        fallBack();
        return;
      }

      for (const m of withMaps) {
        const found = m.maps.find((x) => x.mapName === saved.map);
        if (!found) continue;
        /*
         * Reading a browser store is the "synchronise with an external system"
         * case effects exist for: the value cannot be known during render, and
         * seeding it into initial state would make the server and the client
         * disagree about what is selected. It runs once.
         */
        // eslint-disable-next-line react-hooks/set-state-in-effect
        setMode(m.key);
        setMap(found);
        setPicked({
          bans: saved.bans ?? [],
          allies: saved.allies ?? [],
          enemies: saved.enemies ?? [],
        });
        setMine(typeof saved.mine === 'number' ? saved.mine : null);
        partRef.current = saved.rp && typeof saved.rp.draft === 'string' ? saved.rp : null;
        return;
      }
    } catch {
      // Malformed or blocked storage. An empty board is a fine outcome; a
      // panel that fails to render is not.
    }
  }, [withMaps]);

  /* Written on every change, so whatever is on screen survives a close. */
  useEffect(() => {
    if (!map) return;
    try {
      window.localStorage.setItem(
        STORED_DRAFT,
        JSON.stringify({ map: map.mapName, at: Date.now(), ...picked, mine, rp: partRef.current }),
      );
    } catch {
      // ignored
    }
  }, [map, picked, mine]);

  /*
   * The draft's chance (1.43), from the same reading as the post-game review:
   * teammates plus the pick being tried, against the enemies entered so far.
   * Debounced like the suggestions; cached by URL at the edge.
   */
  useEffect(() => {
    const team = [...picked.allies, ...(mine !== null ? [mine] : [])];
    if (!map || team.length === 0 || picked.enemies.length === 0) {
      // eslint-disable-next-line react-hooks/set-state-in-effect
      setChance(null);
      return;
    }
    const params = new URLSearchParams({ map: map.mapName, mine: team.join(','), theirs: picked.enemies.join(',') });
    // At the same rank as the suggestions (2026-11-26), not every rank's games.
    const rank = panelBracket(ownRank);
    if (rank) params.set('rank', rank);
    const controller = new AbortController();
    const timer = setTimeout(() => {
      fetch(`/api/bubble/chance?${params}`, { signal: controller.signal })
        .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
        .then((data: { chance: number | null }) => {
          const value = typeof data.chance === 'number' ? data.chance : null;
          setChance(value);
          // Bubble Pass (app 1.43): a draft read with picks on both sides.
          if (value !== null) appQuest('draft');
        })
        .catch((err) => {
          if ((err as Error).name !== 'AbortError') setChance(null);
        });
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [map, picked, mine, ownRank]);

  /*
   * Scoring, debounced.
   *
   * Every tap changes the query, and a draft is a burst of taps. Firing per tap
   * would send three requests to answer one question and race their replies —
   * the last one to arrive wins, which is not necessarily the current one.
   */
  useEffect(() => {
    if (!map) return;
    // Far enough down that five the player can field are among them.
    const params = new URLSearchParams({ map: map.mapName, n: '60' });
    if (picked.enemies.length) params.set('enemies', picked.enemies.join(','));
    if (picked.allies.length) params.set('allies', picked.allies.join(','));
    if (picked.bans.length) params.set('bans', picked.bans.join(','));
    // The rank chosen on the Meta tab, so the draft answers for that rank.
    const rank = panelBracket(ownRank);
    if (rank) params.set('rank', rank);

    const controller = new AbortController();
    const timer = setTimeout(() => {
      // Inside the timer, not before it: during the debounce nothing is in
      // flight yet, and a spinner for a request that has not been made is a
      // lie the reader has to wait out.
      setLoading(true);
      fetch(`/api/v1/draft-suggest?${params}`, { signal: controller.signal })
        .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
        .then((data: { picks: Suggestion[]; safe?: SafePick[] }) => {
          setPicks(data.picks);
          setSafe(data.safe ?? []);
        })
        .catch((err) => {
          if ((err as Error).name !== 'AbortError') {
            setPicks([]);
            setSafe([]);
          }
        })
        .finally(() => setLoading(false));
    }, 220);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [map, picked, ownRank]);

  /*
   * What the player can pick in Ranked: Power 11, or free this season. Null
   * without a tag. The strip on top holds only those; the list keeps
   * everyone, the rest dimmed.
   */
  const canPick = useMemo(() => {
    const { owned, free } = account;
    return owned ? (id: number) => (owned.get(id)?.power ?? 0) >= 11 || free.includes(id) : null;
  }, [account]);
  const mineFirst = useMemo(() => {
    const own = canPick && picks ? picks.filter((p) => canPick(p.brawlerId)) : [];
    return own.length > 0 ? own : picks;
  }, [canPick, picks]);

  const chooseMap = (m: PanelMap) => {
    setMap(m);
    setChanging(false);
    // Shared with the other tabs, so the map picked here is the one they open on.
    remember(STORED_MODE, m.mode);
    remember(STORED_MAP, m.mapName);
    panelTrack('panel_map', { tab: 'draft', mode: m.mode, map: m.mapName });
    // Cleared here rather than in the effect: a new map invalidates the old
    // answer, and that is a consequence of the tap, not of the fetch.
    setPicks(null);
    setSafe([]);
    if (reading && reader.payload) {
      // The draft being read is on this map: the board stays, and the reader
      // files the plate on screen under it, so the next draft here needs no tap.
      reader.plate(reader.payload.draft, m.mode, m.mapName);
      return;
    }
    setPicked({ bans: [], allies: [], enemies: [] });
    setMine(null);
  };

  /* One tap back to an empty board, because the next match is a new draft. */
  const clear = () => {
    setPicked({ bans: [], allies: [], enemies: [] });
    setPicking(null);
    setPicks(null);
    setSafe([]);
    setMine(null);
  };

  const add = (slot: Slot, id: number) => {
    // A brawler entered anywhere on the board can no longer be your pick.
    if (mine === id) setMine(null);
    // Reading a draft: the one slot this fills is learned, so it reads next time.
    if (reading && reader.payload) {
      const index = correctedSlot(reader.payload, slot, rejectedRef.current);
      if (index !== null) reader.learn(reader.payload.draft, slot, index, id);
    }
    rejectedRef.current.delete(id);
    setPicked((prev) => {
      // One brawler, one place. A pick cannot also be a ban, and the game
      // would not offer it twice.
      const cleaned: Record<Slot, number[]> = {
        bans: prev.bans.filter((x) => x !== id),
        allies: prev.allies.filter((x) => x !== id),
        enemies: prev.enemies.filter((x) => x !== id),
      };
      if (cleaned[slot].length >= LIMITS[slot]) return cleaned;

      const next = { ...cleaned, [slot]: [...cleaned[slot], id] };

      /*
       * Closes when the slot is full, and not before.
       *
       * It used to close on every pick, which is fine for a single enemy and
       * miserable for six bans: six selections meant six reopenings, and the
       * grid lost its scroll position each time. A slot that holds several
       * things should stay open until it holds them.
       */
      if (next[slot].length >= LIMITS[slot]) setPicking(null);
      return next;
    });
    // Cleared so the next name can be typed straight away; the field keeps
    // focus, so a reader filling bans types, taps, types, taps.
    setQuery('');
  };

  const remove = (slot: Slot, id: number) => {
    // Taken off after the reader put it there: the reader got it wrong, so it stays off.
    const read = partRef.current;
    if (read && (read.bans.includes(id) || read.allies.includes(id) || read.enemies.includes(id) || read.mine === id)) {
      rejectedRef.current.add(id);
    }
    setPicked((prev) => ({ ...prev, [slot]: prev[slot].filter((x) => x !== id) }));
  };

  const taken = new Set([...picked.bans, ...picked.allies, ...picked.enemies]);

  /*
   * What gets banned on this map at the reader's rank (2026-11-25), and the
   * strongest brawlers people leave open. Facts, not advice: the share of
   * games and the map's own win rate.
   */
  const [banRank, setBanRank] = useState<string | null>(null);
  useEffect(() => {
    // Read from storage (the rank chosen on the Meta tab), so after mount.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setBanRank(panelBracket(ownRank));
  }, [ownRank, map]);
  const bans = useBans(banRank);
  const here = map ? bans?.maps[map.mapName] ?? null : null;
  const mostBanned = (here?.bans ?? []).filter(([id, rate]) => rate >= 0.03 && !taken.has(id) && byId.has(id)).slice(0, 6);
  const banHere = new Map(here?.bans ?? []);
  // 2026-12-02: the player's own numbers from the app (panel-mine): their
  // record on this map, and the enemy brawler that beats them most.
  const myStats = useMyStats();
  const myMap = map ? myStats?.maps[map.mapName] ?? null : null;
  const myBest = myMap ? bestOnMap(myMap) : null;
  const myBan = myStats?.ban && !taken.has(myStats.ban.id) && byId.has(myStats.ban.id) ? myStats.ban : null;
  const leftOpen =
    here && map
      ? map.picks.filter((p) => p.score >= 0.52 && (banHere.get(p.brawlerId) ?? 0) < 0.1 && !taken.has(p.brawlerId) && byId.has(p.brawlerId)).slice(0, 4)
      : [];

  /*
   * The map's own best brawlers, offered first.
   *
   * These are the picks and bans a draft on this map actually revolves around,
   * so scanning eight portraits you already expect beats typing a name — and
   * the reader is under a timer. The full roster stays underneath for the ones
   * that surprise you.
   */
  const likely = useMemo(() => {
    if (!map) return [];
    // Banning: the brawlers really banned here come first.
    if (picking === 'bans' && mostBanned.length >= 4) return mostBanned.map(([id]) => byId.get(id)).filter((b): b is LocalBrawler => b !== undefined);
    return map.picks
      .filter((p) => !taken.has(p.brawlerId))
      .slice(0, 8)
      .map((p) => byId.get(p.brawlerId))
      .filter((b): b is LocalBrawler => b !== undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [map, picked, byId, picking, bans]);

  const matches = useMemo(() => {
    const q = query.trim().toLocaleLowerCase(lang);
    const pool = localRoster.filter((b) => !taken.has(b.brawlerId));
    if (!q) return pool;
    // Either name finds it: the game's in this language, or the English one
    // a player may know from videos and the site.
    return pool.filter(
      (b) =>
        b.localName.toLocaleLowerCase(lang).includes(q) || b.brawlerName.toLowerCase().includes(q),
    );
    // `taken` is derived from `picked`; listing it would re-filter every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [query, localRoster, picked, lang]);

  /* One portrait on the board. Enemies open their counters; the rest remove on tap. */
  const slotPortrait = (slot: Slot, id: number, size: number) => {
    const b = byId.get(id);
    return (
      <button
        key={`${slot}${id}`}
        type="button"
        onClick={() => {
          if (slot === 'enemies') setInspect(inspect === id ? null : id);
          else remove(slot, id);
        }}
        aria-pressed={slot === 'enemies' ? inspect === id : undefined}
        title={
          slot === 'enemies'
            ? t('draft.beats', { name: b?.localName ?? String(id) })
            : t('draft.remove', { name: b?.localName ?? String(id) })
        }
        className={`shrink-0 ${slot === 'enemies' && inspect === id ? 'rounded ring-2 ring-brand' : ''}`}
      >
        <Image
          src={b?.imageUrl ?? ''}
          alt={b?.localName ?? ''}
          width={size}
          height={size}
          style={{ width: size, height: size }}
          className={`rounded bg-surface-2 ${slot === 'bans' ? 'opacity-40 grayscale' : slot === 'enemies' ? 'border-2 border-defeat/70' : 'border-2 border-black/60'}`}
          unoptimized
        />
      </button>
    );
  };
  const addButton = (slot: Slot, size: number) => (
    <button
      type="button"
      onClick={() => setPicking(picking === slot ? null : slot)}
      aria-pressed={picking === slot}
      aria-label={t(LONG[slot])}
      style={{ width: size, height: size }}
      className={`grid shrink-0 place-items-center rounded border text-xs font-bold leading-none ${
        picking === slot ? 'border-brand bg-brand/15 text-brand' : 'border-dashed border-border-strong text-muted'
      }`}
    >
      +
    </button>
  );

  return (
    <div className="space-y-2">
      <ReaderBar reader={reader} />
      {/*
        The selector folds away once it has done its job.

        Mode and map chips are two full rows, and in a 375dp-tall window that is
        a fifth of the screen spent restating a choice already made. Collapsed
        to one line, the space goes to the answer — which is the only thing on
        this tab anyone is reading under a draft timer.
      */}
      {map && !changing ? (
        <button
          type="button"
          onClick={() => {
            setChanging(true);
            setPickingMode(true);
          }}
          className="flex w-full items-center gap-1.5 px-1 pb-1 text-start text-[11px]"
        >
          {currentMode?.icon ? (
            <Image
              src={currentMode.icon}
              alt=""
              width={16}
              height={16}
              className="size-4 shrink-0 object-contain"
              unoptimized
            />
          ) : null}
          <span className="font-bold text-accent-2">{name(map.mapName)}</span>
          <span className="text-muted">· {currentMode ? modeName(currentMode) : ''}</span>
          <span className="bz-chip ms-auto shrink-0 px-2 py-0.5">
            {t('chips.change')}
          </span>
        </button>
      ) : (
        <>
          {currentMode && !pickingMode ? (
            <div className="flex items-center gap-1.5 px-1 text-[11px]">
              <button type="button" onClick={() => setPickingMode(true)} className="bz-chip-on inline-flex items-center gap-1 px-2 py-1 leading-tight">
                {currentMode.icon ? (
                  <Image src={currentMode.icon} alt="" width={16} height={16} className="size-4 shrink-0 object-contain" unoptimized />
                ) : null}
                {modeName(currentMode)}
              </button>
              <button type="button" onClick={() => setPickingMode(true)} className="bz-chip ms-auto shrink-0 px-2 py-0.5">
                {t('chips.change')}
              </button>
            </div>
          ) : (
          <div role="group" aria-label="Mode" className="flex flex-wrap gap-1 px-1 text-[11px]">
            {withMaps.map((m) => (
              <button
                key={m.key ?? 'all'}
                type="button"
                onClick={() => {
                  setMode(m.key);
                  setMap(null);
                  setPickingMode(false);
                }}
                aria-pressed={m.key === mode}
                className={`inline-flex items-center gap-1 px-2 py-1 leading-tight ${
                  m.key === mode
                    ? 'bz-chip-on'
                    : 'bz-chip'
                }`}
              >
                {/* Same icon as the Meta tab's chips: the badge the game shows
                    in the corner of the draft, read faster than the word. */}
                {m.icon ? (
                  <Image
                    src={m.icon}
                    alt=""
                    width={16}
                    height={16}
                    className={`size-4 shrink-0 object-contain ${m.key === mode ? '' : 'opacity-80'}`}
                    unoptimized
                  />
                ) : null}
                {modeName(m)}
              </button>
            ))}
          </div>
          )}

          {currentMode ? (
            <div role="group" aria-label="Map" className="flex flex-wrap gap-1 px-1 text-[11px]">
              {[...currentMode.maps]
                .sort((a, b) => name(a.mapName).localeCompare(name(b.mapName), lang))
                .map((m) => (
                <button
                  key={m.mapName}
                  type="button"
                  onClick={() => chooseMap(m)}
                  aria-pressed={map?.mapName === m.mapName}
                  className={`px-2 py-1 leading-tight ${
                    map?.mapName === m.mapName
                      ? 'bz-chip-map-on'
                      : 'bz-chip'
                  }`}
                >
                  {name(m.mapName)}
                </button>
              ))}
            </div>
          ) : null}
        </>
      )}

      {map && !changing && myMap && myMap.w + myMap.l >= 2 ? (
        <p className="px-1 text-[11px] leading-tight text-muted">
          <span className="font-bold text-foreground">{t('draft.youHere', { w: myMap.w, l: myMap.l })}</span>
          {myBest && byId.has(myBest.id) ? (
            <span> · {t('draft.youBest', { brawler: byId.get(myBest.id)?.localName ?? '', w: myBest.w, l: myBest.l })}</span>
          ) : null}
        </p>
      ) : null}

      {!map ? (
        <p className="px-2 py-6 text-center text-xs leading-relaxed text-muted">
          {t('draft.pickMap')}
        </p>
      ) : (
        <>
          {/*
            The answer first (2.4). With the draft reader filling the board,
            the board is no longer what the player works on: what to pick is.
            The top five sit above everything, one tap tries one; the full list
            with its reasons stays below.
          */}
          <BestStrip picks={mineFirst} loading={loading} byId={byId} mine={mine} onTry={(id) => setMine(mine === id ? null : id)} />
          {/*
            One row, not three cards.

            Three full-width cards cost 150px of a 375px window to hold at most
            eleven small portraits, and "Your team" wrapped onto a second line
            for no reason at all. Grouped on one line the board reads as what it
            is — the state of the draft — and the suggestions start above the
            fold instead of below it.
          */}
          {/*
            The board (1.43): bans on top, then the two teams facing each other
            with the draft's chance between them. The gold slot is your own
            pick: tap a suggestion below to try it and the chance follows.
          */}
          <div className="bz-panel space-y-1.5 px-2 py-1.5">
            <div className="flex items-center gap-1">
              <span className="w-8 shrink-0 text-[9px] font-bold uppercase tracking-wide text-muted">
                {t('draft.ban')}
                {picked.bans.length > 0 ? <span className="block tabular-nums text-muted/70">{picked.bans.length}/{LIMITS.bans}</span> : null}
              </span>
              {picked.bans.map((id) => slotPortrait('bans', id, 22))}
              {picked.bans.length < LIMITS.bans ? addButton('bans', 22) : null}
              {picked.bans.length + picked.allies.length + picked.enemies.length > 0 || mine !== null ? (
                <button
                  type="button"
                  onClick={clear}
                  className="ms-auto shrink-0 rounded border border-border px-1.5 py-0.5 text-[9px] font-bold uppercase tracking-wide text-muted"
                >
                  {t('draft.clear')}
                </button>
              ) : null}
            </div>
            <div className="flex items-center gap-1.5">
              <div className="flex shrink-0 items-center gap-1">
                <span className="w-8 shrink-0 text-[9px] font-bold uppercase tracking-wide text-muted">{t('draft.you')}</span>
                {picked.allies.map((id) => slotPortrait('allies', id, 30))}
                {picked.allies.length < LIMITS.allies ? addButton('allies', 30) : null}
                {mine !== null ? (
                  <button
                    type="button"
                    onClick={() => setMine(null)}
                    title={t('draft.remove', { name: byId.get(mine)?.localName ?? String(mine) })}
                    className="relative shrink-0"
                  >
                    <Image
                      src={byId.get(mine)?.imageUrl ?? ''}
                      alt={byId.get(mine)?.localName ?? ''}
                      width={30}
                      height={30}
                      className="size-[30px] rounded border-2 border-brand bg-surface-2"
                      unoptimized
                    />
                    <span className="absolute -end-1 -top-1 grid size-3.5 place-items-center rounded-full bg-brand text-[8px] font-black text-brand-ink">★</span>
                  </button>
                ) : (
                  <span
                    title={t('draft.tryHint')}
                    className="grid size-[30px] shrink-0 place-items-center rounded border-2 border-dashed border-brand/70 text-xs font-black text-brand"
                  >
                    ?
                  </span>
                )}
              </div>
              <ChanceMeter chance={chance} />
              <div className="flex shrink-0 items-center gap-1">
                {picked.enemies.map((id) => slotPortrait('enemies', id, 30))}
                {picked.enemies.length < LIMITS.enemies ? addButton('enemies', 30) : null}
                <span className="shrink-0 text-[9px] font-bold uppercase tracking-wide text-muted">{t('draft.vs')}</span>
              </div>
            </div>
          </div>

          {picking ? (
            <BrawlerPicker
              matches={matches}
              likely={likely}
              query={query}
              onQuery={setQuery}
              onPick={(id) => add(picking, id)}
              onClose={() => setPicking(null)}
              label={t(LONG[picking])}
              remaining={LIMITS[picking] - picked[picking].length}
            />
          ) : null}

          {inspect !== null && picked.enemies.includes(inspect) ? (
            <EnemyCounters
              id={inspect}
              ownRank={ownRank}
              byId={byId}
              onRemove={() => {
                remove('enemies', inspect);
                setInspect(null);
              }}
              onClose={() => setInspect(null)}
            />
          ) : null}

          {/* While the bans are still open: who gets banned here, one tap each. */}
          {picked.allies.length + picked.enemies.length === 0 && mine === null && picking !== 'bans' && picked.bans.length < LIMITS.bans && (mostBanned.length > 0 || myBan) ? (
            <div className="bz-panel flex flex-wrap items-start gap-x-3 gap-y-1.5 px-2 py-1.5">
              {myBan ? (
                <BanFaces
                  title={t('draft.yourBan')}
                  rows={[{ id: myBan.id, value: `${myBan.lost}/${myBan.of}`, tone: 'text-defeat' }]}
                  byId={byId}
                  onPick={(id) => add('bans', id)}
                />
              ) : null}
              {mostBanned.length > 0 ? (
              <BanFaces
                title={here?.wide ? `${t('draft.mostBanned')} · ${t('bracket.all')}` : t('draft.mostBanned')}
                rows={mostBanned.map(([id, rate]) => ({ id, value: `${Math.round(rate * 100)}%`, tone: 'text-defeat' }))}
                byId={byId}
                onPick={(id) => add('bans', id)}
              />
              ) : null}
              {leftOpen.length > 0 ? (
                <BanFaces
                  title={t('draft.leftOpen')}
                  rows={leftOpen.map((p) => ({ id: p.brawlerId, value: `${(p.score * 100).toFixed(0)}%`, tone: 'text-victory' }))}
                  byId={byId}
                  onPick={(id) => add('bans', id)}
                />
              ) : null}
            </div>
          ) : null}

          {/* Before the enemy has picked: what is hard to punish here. */}
          {picked.enemies.length === 0 && safe.length > 0 ? <SafePicks safe={safe} byId={byId} /> : null}

          <Suggestions picks={picks && picks.slice(0, LISTED)} canPick={canPick} loading={loading} byId={byId} mine={mine} onTry={(id) => setMine(mine === id ? null : id)} />
        </>
      )}
    </div>
  );
}

/** The five best picks as they stand, big enough to read at a glance under a draft timer. */
function BestStrip({
  picks,
  loading,
  byId,
  mine,
  onTry,
}: {
  picks: Suggestion[] | null;
  loading: boolean;
  byId: Map<number, LocalBrawler>;
  mine: number | null;
  onTry: (id: number) => void;
}) {
  const { t } = usePanelI18n();
  if (!picks || picks.length === 0) return null;
  return (
    <div className={`bz-panel px-2 py-1.5 ${loading ? 'opacity-60' : ''}`}>
      <p className="text-[9px] font-bold uppercase tracking-wide text-brand">{t('draft.bestNow')}</p>
      <div className="mt-1 flex justify-between gap-1">
        {picks.slice(0, 5).map((pick, index) => {
          const b = byId.get(pick.brawlerId);
          const on = mine === pick.brawlerId;
          return (
            <button
              key={pick.brawlerId}
              type="button"
              onClick={() => onTry(pick.brawlerId)}
              aria-pressed={on}
              title={b?.localName ?? pick.brawlerName}
              className="flex min-w-0 flex-1 flex-col items-center gap-0.5"
            >
              <span className="relative block">
                <Image
                  src={b?.imageUrl ?? ''}
                  alt={b?.localName ?? pick.brawlerName}
                  width={44}
                  height={44}
                  className={`size-11 rounded bg-surface-2 ${
                    on ? 'border-2 border-brand' : index === 0 ? 'border-2 border-brand/70' : 'border-2 border-black/60'
                  }`}
                  unoptimized
                />
                <span
                  aria-hidden
                  className={`absolute -start-1 -top-1 grid size-4 place-items-center rounded-full text-[9px] font-black tabular-nums ${
                    index === 0 ? 'bg-brand text-brand-ink' : 'bg-surface-3 text-foreground'
                  }`}
                >
                  {index + 1}
                </span>
              </span>
              <span className="block w-full truncate text-center text-[9px] font-bold leading-tight">{b?.localName ?? pick.brawlerName}</span>
              <span className="text-[10px] font-black tabular-nums leading-none text-victory">{(pick.total * 100).toFixed(1)}%</span>
            </button>
          );
        })}
      </div>
    </div>
  );
}

/** A row of faces to ban with one tap, each with its number under it. */
function BanFaces({
  title,
  rows,
  byId,
  onPick,
}: {
  title: string;
  rows: { id: number; value: string; tone: string }[];
  byId: Map<number, LocalBrawler>;
  onPick: (id: number) => void;
}) {
  return (
    <div className="min-w-0">
      <p className="text-[9px] font-bold uppercase tracking-wide text-muted">{title}</p>
      <div className="mt-1 flex gap-1.5">
        {rows.map((r) => {
          const b = byId.get(r.id);
          return (
            <button key={r.id} type="button" onClick={() => onPick(r.id)} title={b?.localName} className="flex flex-col items-center gap-0.5">
              <Image src={b?.imageUrl ?? ''} alt={b?.localName ?? ''} width={30} height={30} className="size-[30px] rounded border-2 border-black/60 bg-surface-2" unoptimized />
              <span className={`text-[10px] font-black tabular-nums leading-none ${r.tone}`}>{r.value}</span>
            </button>
          );
        })}
      </div>
    </div>
  );
}

/**
 * Ninety brawlers in a window this size, made findable.
 *
 * Two ways in, because a draft has two kinds of moment. Most of the time the
 * brawler being banned or countered is one of the handful this map revolves
 * around, and scanning eight portraits you already expect is faster than
 * typing. The rest of the time it is a surprise, and then a search box beats
 * scrolling ninety.
 *
 * The field keeps focus and clears after each pick, so filling six bans is
 * type-tap-type-tap rather than six trips through a menu.
 */
function BrawlerPicker({
  matches,
  likely,
  query,
  onQuery,
  onPick,
  onClose,
  label,
  remaining,
}: {
  matches: LocalBrawler[];
  likely: LocalBrawler[];
  query: string;
  onQuery: (q: string) => void;
  onPick: (id: number) => void;
  onClose: () => void;
  label: string;
  remaining: number;
}) {
  const searching = query.trim().length > 0;
  const { t } = usePanelI18n();

  return (
    <div className="bz-panel space-y-1.5 p-2">
      <div className="flex items-center gap-1.5">
        {/*
          No autoFocus, and that single word was most of the problem.
          
          Focusing on open raised the keyboard the instant the picker appeared,
          which covered the shortlist that exists precisely so most picks need
          no typing — the fast path was hidden by the slow one before the reader
          could see it. The field is still there for the pick that surprises
          you; it just waits to be asked for.
        */}
        <input
          type="search"
          value={query}
          onChange={(e) => onQuery(e.target.value)}
          placeholder={label}
          className="min-w-0 flex-1 rounded-lg border border-border bg-surface-2 px-2 py-1.5 text-xs outline-none focus:border-brand/50"
        />
        <span className="shrink-0 text-[10px] tabular-nums text-muted">{t('draft.left', { n: remaining })}</span>
        <button
          type="button"
          onClick={onClose}
          aria-label={t('draft.close')}
          className="shrink-0 rounded border border-border px-1.5 py-1 text-[10px] font-bold text-muted"
        >
          {t('draft.done')}
        </button>
      </div>

      {/* The shortlist, hidden the moment a search narrows things itself. */}
      {!searching && likely.length > 0 ? (
        <>
          <p className="px-0.5 text-[9px] font-bold uppercase tracking-wide text-brand">
            {t('draft.likely')}
          </p>
          <div className="flex flex-wrap gap-1">
            {likely.map((b) => (
              <PickerTile key={b.brawlerId} brawler={b} onPick={onPick} />
            ))}
          </div>
          <p className="px-0.5 pt-0.5 text-[9px] font-bold uppercase tracking-wide text-muted">
            {t('draft.everyone')}
          </p>
        </>
      ) : null}

      <div className="flex max-h-[8rem] flex-wrap gap-1 overflow-y-auto">
        {matches.map((b) => (
          <PickerTile key={b.brawlerId} brawler={b} onPick={onPick} />
        ))}

        {matches.length === 0 ? (
          <p className="w-full px-1 py-3 text-center text-xs text-muted">
            {t('draft.noName')}
          </p>
        ) : null}
      </div>
    </div>
  );
}

function PickerTile({
  brawler,
  onPick,
}: {
  brawler: LocalBrawler;
  onPick: (id: number) => void;
}) {
  return (
    <button
      type="button"
      onClick={() => onPick(brawler.brawlerId)}
      title={brawler.localName}
      className="w-9 text-center"
    >
      <span className="relative block">
      <Image
        src={brawler.imageUrl}
        alt={brawler.localName}
        width={34}
        height={34}
        className="size-[34px] rounded bg-surface-2"
        loading="lazy"
        unoptimized
      />
      <BalanceDot brawlerId={brawler.brawlerId} />
      </span>
      <span className="block truncate text-[8px] leading-tight text-muted">
        {brawler.localName}
      </span>
    </button>
  );
}

/**
 * What to take, and why.
 *
 * The three inputs are printed beside the total rather than folded into it. A
 * suggestion a reader cannot check is indistinguishable from a guess dressed up
 * in a percentage, and mid-draft the *reason* is often what decides it — a pick
 * that is merely strong here is a different call from one that is strong here
 * *and* answers what they just took.
 */
/**
 * The first-pick strip (2026-11-06): three brawlers that are strong on this
 * map and whose worst answer here costs the least, each with that answer.
 * Shown only until the first enemy is entered; after that the suggestion list
 * already weighs the real counters.
 */
function SafePicks({ safe, byId }: { safe: SafePick[]; byId: Map<number, LocalBrawler> }) {
  const { t } = usePanelI18n();
  const signed = (edge: number) => `${edge >= 0 ? '+' : '−'}${Math.abs(edge * 100).toFixed(1)}`;
  return (
    <section className="bz-panel overflow-hidden">
      <header className="flex items-center justify-between gap-2 px-2 pt-1.5">
        <h3 className="flex shrink-0 items-center gap-1 text-[11px] font-black uppercase tracking-wide text-victory">
          <ShieldCheck className="size-3.5" aria-hidden />
          {t('draft.safeTitle')}
        </h3>
        <span className="truncate text-[9px] text-muted">{t('draft.safeHint')}</span>
      </header>
      <ul className="grid grid-cols-3 gap-1.5 p-1.5">
        {safe.map((pick) => {
          const b = byId.get(pick.brawlerId);
          const w = pick.worst ? byId.get(pick.worst.brawlerId) : undefined;
          return (
            <li key={pick.brawlerId} className="flex min-w-0 flex-col items-center gap-0.5 rounded-lg bg-surface-2/60 px-1 py-1.5 text-center">
              <Image
                src={b?.imageUrl ?? ''}
                alt=""
                width={32}
                height={32}
                className="size-8 rounded bg-surface-2 ring-2 ring-victory/40"
                loading="lazy"
                unoptimized
              />
              <span className="w-full truncate text-[11px] font-bold leading-tight">{b?.localName ?? pick.brawlerName}</span>
              <span className="text-[9px] leading-tight text-muted">{t('draft.map', { n: (pick.mapScore * 100).toFixed(0) })}</span>
              {pick.worst ? (
                <span
                  className={`flex items-center gap-1 text-[9px] leading-tight ${pick.worst.edge < 0 ? 'text-defeat/80' : 'text-victory/80'}`}
                  title={w?.localName ?? pick.worst.brawlerName}
                >
                  {t('draft.worst')}
                  <Image
                    src={w?.imageUrl ?? ''}
                    alt={w?.localName ?? pick.worst.brawlerName}
                    width={12}
                    height={12}
                    className="size-3 rounded-sm bg-surface-2"
                    loading="lazy"
                    unoptimized
                  />
                  {signed(pick.worst.edge)}
                </span>
              ) : null}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function Suggestions({
  picks,
  canPick,
  loading,
  byId,
  mine,
  onTry,
}: {
  picks: Suggestion[] | null;
  /** Null when the player's brawlers are not known. */
  canPick: ((id: number) => boolean) | null;
  loading: boolean;
  byId: Map<number, LocalBrawler>;
  /** The pick being tried in the gold slot (1.43). */
  mine: number | null;
  onTry: (id: number) => void;
}) {
  const { t } = usePanelI18n();
  if (picks === null) {
    return <p className="px-2 py-4 text-center text-xs text-muted">{t('draft.reading')}</p>;
  }

  if (picks.length === 0) {
    return (
      <p className="px-2 py-4 text-center text-xs leading-relaxed text-muted">
        {t('draft.notEnough')}
      </p>
    );
  }

  return (
    <>
    <p className="px-1 text-[10px] text-muted">{t('draft.tryHint')}</p>
    <ol className={`bz-panel divide-y divide-border overflow-hidden ${loading ? 'opacity-60' : ''}`}>
      {picks.map((pick, index) => {
        const b = byId.get(pick.brawlerId);
        return (
          <li key={pick.brawlerId}>
            <button
              type="button"
              onClick={() => onTry(pick.brawlerId)}
              aria-pressed={mine === pick.brawlerId}
              className={`flex w-full items-center gap-2 px-2 py-1 text-start ${canPick && !canPick(pick.brawlerId) ? 'opacity-45' : ''} ${mine === pick.brawlerId ? 'bg-brand/15 shadow-[inset_3px_0_0_var(--brand)]' : ''}`}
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

            <Image
              src={b?.imageUrl ?? ''}
              alt=""
              width={28}
              height={28}
              className="size-7 shrink-0 rounded bg-surface-2"
              loading="lazy"
              unoptimized
            />

            <span className="min-w-0 flex-1">
              <span className="block truncate text-xs font-bold leading-tight">
                {b?.localName ?? pick.brawlerName}
              </span>
              <span className="flex gap-1.5 text-[9px] leading-tight text-muted">
                {/*
                  The battle count appears only when it is thin.
                  Printing it on every row would spend the width on a number
                  that is usually reassuring and never acted on; printing it
                  when it is small is the only time it changes a decision — a
                  61% off twelve battles and a 61% off two hundred are not the
                  same claim, and the list cannot show that any other way.
                */}
                <span>{t('draft.map', { n: (pick.mapScore * 100).toFixed(0) })}</span>
                {pick.battles < THIN_SAMPLE ? (
                  <span className="text-defeat/70">{t('draft.battles', { n: pick.battles })}</span>
                ) : null}
                {pick.counterEdge !== null ? (
                  <span className={pick.counterEdge >= 0 ? 'text-victory/80' : 'text-defeat/80'}>
                    {t('draft.vsEdge', {
                      n: `${pick.counterEdge >= 0 ? '+' : '−'}${Math.abs(pick.counterEdge * 100).toFixed(1)}`,
                    })}
                  </span>
                ) : null}
                {pick.allyEdge !== null ? (
                  <span className={pick.allyEdge >= 0 ? 'text-victory/80' : 'text-defeat/80'}>
                    {t('draft.withEdge', {
                      n: `${pick.allyEdge >= 0 ? '+' : '−'}${Math.abs(pick.allyEdge * 100).toFixed(1)}`,
                    })}
                  </span>
                ) : null}
              </span>
            </span>

            <span className="shrink-0 text-[11px] font-black tabular-nums text-victory">
              {(pick.total * 100).toFixed(1)}%
            </span>
            </button>
          </li>
        );
      })}
    </ol>
    </>
  );
}

interface Counter {
  brawlerId: number;
  winRate: number;
  edge: number;
  games: number;
}

/**
 * Who beats the enemy just tapped: its best counters in Ranked, at the rank
 * chosen on the Meta tab when that rank has enough battles, else every rank's
 * (see /api/v1/counters). The draft list below already folds counters into
 * its scores; this answers the narrower question a player asks mid-draft --
 * "what do I put into that one?" -- and is the same list as the site's
 * counters page for that brawler.
 */
function EnemyCounters({
  id,
  ownRank,
  byId,
  onRemove,
  onClose,
}: {
  id: number;
  ownRank: string | null;
  byId: Map<number, LocalBrawler>;
  onRemove: () => void;
  onClose: () => void;
}) {
  const { t, lang } = usePanelI18n();
  const [counters, setCounters] = useState<Counter[] | null>(null);
  // The site's full counters page, in the panel's language where the site has
  // it. The app opens any link outside the panel in the phone's browser.
  const prefix = sitePrefix(lang);
  const english = byId.get(id)?.brawlerName;
  const name = byId.get(id)?.localName ?? String(id);

  useEffect(() => {
    const params = new URLSearchParams({ brawler: String(id) });
    const rank = panelBracket(ownRank);
    if (rank) params.set('rank', rank);
    const controller = new AbortController();
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setCounters(null);
    fetch(`/api/v1/counters?${params}`, { signal: controller.signal })
      .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
      .then((data: { counters: Counter[] }) => setCounters(data.counters))
      .catch((err) => {
        if ((err as Error).name !== 'AbortError') setCounters([]);
      });
    return () => controller.abort();
  }, [id, ownRank]);

  return (
    <div className="bz-panel space-y-1.5 px-2 py-2">
      <div className="flex items-center gap-2">
        <span className="min-w-0 flex-1 truncate text-xs font-bold">{t('draft.beats', { name })}</span>
        <button
          type="button"
          onClick={onRemove}
          className="shrink-0 rounded border border-border px-1.5 py-0.5 text-[9px] font-bold uppercase tracking-wide text-muted"
        >
          {t('draft.removeShort')}
        </button>
        <button
          type="button"
          onClick={onClose}
          aria-label={t('draft.close')}
          className="shrink-0 px-1 text-sm leading-none text-muted"
        >
          ×
        </button>
      </div>

      {counters === null ? (
        <p className="text-[10px] text-muted">{t('draft.reading')}</p>
      ) : counters.length === 0 ? (
        <p className="text-[10px] text-muted">{t('draft.noCounters', { name })}</p>
      ) : (
        <ol className="flex flex-wrap gap-1.5">
          {counters.map((c) => {
            const b = byId.get(c.brawlerId);
            return (
              <li key={c.brawlerId} className="flex items-center gap-1 rounded bg-surface-2/70 py-0.5 pe-1.5 ps-0.5">
                <Image
                  src={b?.imageUrl ?? ''}
                  alt=""
                  width={22}
                  height={22}
                  className="size-[22px] rounded bg-surface-2"
                  unoptimized
                />
                <span className="text-[10px] font-bold leading-none">{b?.localName ?? c.brawlerId}</span>
                <span className="text-[10px] font-black tabular-nums leading-none text-victory">
                  {(c.winRate * 100).toFixed(0)}%
                </span>
              </li>
            );
          })}
        </ol>
      )}
      {english ? (
        <a
          href={`${prefix}/brawlers/${slugify(english)}/counters`}
          className="block text-[10px] font-semibold text-brand"
        >
          {t('draft.allCounters')}
        </a>
      ) : null}
    </div>
  );
}

/**
 * The draft's chance to win (1.43), between the two teams on the board.
 * Before both sides have a pick it says what it needs instead of a number.
 */
function ChanceMeter({ chance }: { chance: number | null }) {
  const { t } = usePanelI18n();
  if (chance === null) {
    return <span className="min-w-0 flex-1 truncate text-center text-[9px] leading-tight text-muted">{t('draft.chanceEmpty')}</span>;
  }
  const pct = Math.round(chance * 100);
  const tone = chance > 0.55 ? 'text-victory' : chance < 0.45 ? 'text-defeat' : 'text-foreground';
  return (
    <span className="flex min-w-0 flex-1 flex-col items-center gap-0.5" aria-label={t('draft.chance', { n: pct })}>
      <span className={`display text-[17px] leading-none tabular-nums ${tone}`}>{pct}%</span>
      <span className="flex h-1.5 w-full overflow-hidden rounded-full bg-defeat/55">
        <span className="bz-bar-fill block h-full rounded-full bg-brand transition-[width] duration-300" style={{ width: `${pct}%` }} />
      </span>
      <span className="truncate text-[8px] font-bold uppercase leading-none text-muted">{t('draft.chanceLabel')}</span>
    </span>
  );
}
