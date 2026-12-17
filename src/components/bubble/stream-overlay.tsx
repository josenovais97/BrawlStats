'use client';

/**
 * The stream overlay (2026-12-17): one card for an OBS browser source. Rank,
 * elo, the elo won or lost and the Ranked record since the overlay came up,
 * and the way to the next rank. Settings ride in the URL the app gives:
 * ?tag=, &theme=, &lang=. Asks the site once a minute; everything about the
 * stream so far is kept in the browser source (lib/stream-overlay).
 */
import { useEffect, useState } from 'react';

import { eloChange, overlayTheme, record, updateTally, type OverlayData, type OverlayTheme, type Tally } from '@/lib/stream-overlay';

const POLL_MS = 60_000;
const KEY = 'brawlzone.overlay.tally';

const LOOKS: Record<OverlayTheme, { card: React.CSSProperties; accent: string }> = {
  navy: { card: { background: 'rgba(13,19,46,0.88)', border: '3px solid #2b3a78' }, accent: '#ffc53d' },
  clear: { card: { background: 'transparent', border: '3px solid transparent' }, accent: '#ffc53d' },
  obsidian: { card: { background: 'rgba(18,15,26,0.92)', border: '3px solid #3d3550' }, accent: '#ffc53d' },
  ruby: { card: { background: 'linear-gradient(135deg, rgba(44,4,16,0.92), rgba(143,15,42,0.88))', border: '3px solid #ff5c7a' }, accent: '#ffb3c2' },
  galaxy: { card: { background: 'linear-gradient(135deg, rgba(20,8,46,0.92), rgba(67,48,201,0.86))', border: '3px solid #9a5cff' }, accent: '#ff9ae8' },
  holo: {
    card: { background: 'linear-gradient(rgba(26,16,51,0.9), rgba(26,16,51,0.9)) padding-box, linear-gradient(120deg, #c7a8ff, #ffb3e6, #5a8fd6) border-box', border: '3px solid transparent' },
    accent: '#ffb3e6',
  },
  gold: { card: { background: 'linear-gradient(135deg, rgba(36,24,4,0.92), rgba(90,62,8,0.88))', border: '3px solid #ffc53d', boxShadow: '0 0 18px rgba(255,197,61,0.45)' }, accent: '#ffd56b' },
};

function readTally(): Tally | null {
  try {
    const raw = localStorage.getItem(KEY);
    return raw ? (JSON.parse(raw) as Tally) : null;
  } catch {
    return null;
  }
}

export function StreamOverlay() {
  const [params, setParams] = useState<{ tag: string; theme: string | null; lang: string | null } | null>(null);
  const [data, setData] = useState<OverlayData | null>(null);
  const [tally, setTally] = useState<Tally | null>(null);
  const [missing, setMissing] = useState(false);

  useEffect(() => {
    const q = new URLSearchParams(window.location.search);
    // The URL is only known in the browser: the page is one static file.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setParams({ tag: (q.get('tag') ?? '').replace(/[^0-9A-Za-z]/g, '').toUpperCase(), theme: q.get('theme'), lang: q.get('lang') });
    if (q.get('reset') === '1') {
      try {
        localStorage.removeItem(KEY);
      } catch {
        // ignored
      }
    }
  }, []);

  useEffect(() => {
    if (!params?.tag) return;
    let live = true;
    const ask = () => {
      const url = `/api/bubble/overlay?tag=${params.tag}${params.lang ? `&lang=${encodeURIComponent(params.lang)}` : ''}`;
      fetch(url)
        .then((r) => (r.ok ? (r.json() as Promise<OverlayData>) : Promise.reject(new Error(String(r.status)))))
        .then((d) => {
          if (!live) return;
          const next = updateTally(readTally(), params.tag, d, Date.now());
          try {
            localStorage.setItem(KEY, JSON.stringify(next));
          } catch {
            // A source without storage counts from each reload.
          }
          setData(d);
          setTally(next);
          setMissing(false);
        })
        .catch((e: Error) => {
          // A missing player says so; a network blip keeps the last card up.
          if (live && e.message === '404') setMissing(true);
        });
    };
    ask();
    const timer = setInterval(ask, POLL_MS);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, [params]);

  if (!params) return null;
  const theme = overlayTheme(params.theme, data?.supporter === true);
  const look = LOOKS[theme];
  const shadow = theme === 'clear' ? '0 2px 4px rgba(0,0,0,0.9), 0 0 2px rgba(0,0,0,0.9)' : '0 2px 0 rgba(0,0,0,0.35)';

  if (!params.tag || missing) {
    return (
      <div data-overlay className="m-3 inline-block rounded-2xl px-4 py-3 text-[15px] font-bold text-white" style={{ ...look.card, textShadow: shadow }}>
        brawlzone.net/bubble/overlay?tag=YOURTAG
      </div>
    );
  }
  if (!data || !tally) return <div data-overlay />;

  const { wins, losses } = record(tally);
  const change = eloChange(tally, data.elo);
  const n = (x: number) => x.toLocaleString(params.lang ?? 'en');

  return (
    <div
      data-overlay
      className="m-3 flex w-[600px] items-center gap-4 rounded-2xl px-4 py-3 text-white"
      style={{ ...look.card, textShadow: shadow }}
    >
      {data.rankIcon ? (
        // eslint-disable-next-line @next/next/no-img-element
        <img src={data.rankIcon} alt="" width={84} height={84} className="size-[84px] shrink-0 object-contain drop-shadow-[0_3px_0_rgba(0,0,0,0.35)]" />
      ) : null}
      <div className="min-w-0 flex-1">
        <div className="display truncate text-[26px] leading-tight">{data.name}</div>
        <div className="display mt-0.5 flex items-baseline gap-2 text-[20px] leading-tight">
          <span style={{ color: look.accent }}>{data.rank ?? ''}</span>
          {data.elo !== null ? <span className="text-white/90">{n(data.elo)}</span> : null}
        </div>
        {data.share !== null && data.next ? (
          <div className="mt-2 flex items-center gap-2">
            <div className="h-2.5 flex-1 overflow-hidden rounded-full bg-black/45">
              <div className="h-full rounded-full" style={{ width: `${Math.round(Math.max(0, Math.min(1, data.share)) * 100)}%`, background: look.accent }} />
            </div>
            {data.nextIcon ? (
              // eslint-disable-next-line @next/next/no-img-element
              <img src={data.nextIcon} alt="" width={26} height={26} className="size-[26px] shrink-0 object-contain" />
            ) : null}
          </div>
        ) : null}
      </div>
      <div className="shrink-0 text-end">
        <div className="display text-[40px] leading-none">
          <span style={{ color: '#5dff8a' }}>{wins}</span>
          <span className="text-white/70">–</span>
          <span style={{ color: '#ff6b6b' }}>{losses}</span>
        </div>
        {change !== null ? (
          <div className="display mt-1 text-[22px] leading-none" style={{ color: change > 0 ? '#5dff8a' : change < 0 ? '#ff6b6b' : '#ffffffb3' }}>
            {change > 0 ? '+' : change < 0 ? '−' : '±'}
            {n(Math.abs(change))}
          </div>
        ) : null}
        <div className="mt-1.5 text-[11px] font-bold tracking-wide text-white/70">brawlzone.net</div>
      </div>
    </div>
  );
}
