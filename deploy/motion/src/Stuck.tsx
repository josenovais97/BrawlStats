// "Stuck in Ranked?" (2026-12-22): the Bubble install Short. Owner: "do a video
// that will go viral! like stuck in ranked?! You might be losing the game before it
// even starts!"; the panel over the game is the reason to install, and for
// Supporters it fills itself. The film posted by hand that day (ops/stuck), made
// automatic: brawlzone-viral `stuck`, two or three times a week.
//
// Each episode brings one Ranked map at Mythic (plan.st): the pick people make a
// lot that loses there (trap), the panel's own best pick (best), the real panel on
// that map photographed for it (stuck-shots.mjs) and when the voice says what
// (t, timed by make.py). The rest is the film's: the owner's real draft (frames
// 1-400, names blurred) carries the hook, the tap and the Draft reader filling the
// panel in (its own pages, percentages painted out). Drum Or Bass, drop at 11.2 s.
import React from 'react';
import {Img, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {BODY, H, HEAD, W, clamp} from './theme';
import {Bubble, Rays, RingArt, lerp, outExpo, punch, spring} from './TourKit';

const GOLD = '#FFC62E', MINT = '#3DF5C8', RED = '#FF3B5C', GREEN = '#35F08E', INK = '#090B22', VOID = '#05061A', WHITE = '#FFFFFF';
const GW = 1620, GH = 722;
const SPB = 60 / 174, DROP = 11.2;
const beat = (k: number) => DROP + k * SPB;
const S2 = 3.6, S4 = 16.3, S5 = 22.3;
const NOVA = 'ui/nova.png';

type Brawler = {name: string; face: string; pct: string; games: string};
type Box = {x: number; y: number; w: number; h: number};
type Ep = {
  map: string; mapName: string; days: number; mode: string; color: string; mapImg: string | null; modeIcon: string | null; league: string | null;
  trap: Brawler; best: Brawler; panel: {img: string; w: number; h: number; tag: string; box: Box};
  t: {l3: number; mythic: number; trap: number; trapNum: number; of: number | null; l4: number; best: number; bestNum: number; l5: number};
};

const pad = (n: number) => String(Math.round(n)).padStart(4, '0');
const clock = (keys: number[][], t: number) => {
  if (t <= keys[0][0]) return keys[0][1];
  for (let i = 1; i < keys.length; i++) if (t < keys[i][0]) return lerp(keys[i - 1][1], keys[i][1], (t - keys[i - 1][0]) / (keys[i][0] - keys[i - 1][0]));
  return keys[keys.length - 1][1];
};
const io = (u: number) => (u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2);
/** The largest size up to `size` at which a line of Nougat capitals fits `width`. */
const fit = (text: string, size: number, width = 1000) => Math.min(size, width / (0.62 * Math.max(1, text.length)));

// ------------------------------------------------------------------ the draft, the bubble, the panel
const BUB = {x: 1557, y: 184, r: 54};
const PX = 682, PW = 808, PR = 30, HEAD_H = 70, PS = PW / 1200;
const slot = (x: number, y: number) => [PX + x * PS, HEAD_H + y * PS];

// The reads, each landing on a beat (the frame where the reader read it).
const READS = [19, 56, 139, 196, 280, 316, 373];
const RD = [
  {at: beat(19), game: [[782, 37]], slot: [slot(245, 255)], wide: true},
  {at: beat(21), game: [[548, 287]], slot: [slot(192, 725)]},
  {at: beat(23), game: [[548, 134]], slot: [slot(270, 725)]},
  {at: beat(25), game: [[134, 147], [174, 287]], slot: [slot(205, 822), slot(412, 822)]},
  {at: beat(27), game: [[528, 425]], slot: [slot(347, 725)]},
  {at: beat(29), game: [[200, 684], [341, 684], [474, 684]], slot: [slot(427, 725), slot(427, 725), slot(427, 725)]},
  {at: beat(31), game: [[174, 287]], slot: [slot(412, 822)]},
] as {at: number; game: number[][]; slot: number[][]; wide?: boolean}[];
const FLY = 0.22;

/** Which recording frame shows at film time t. Before the drop it never reaches the
 *  owner's own lock (frame 373): the episode's brawlers are someone else. */
const frameAt = (t: number) => {
  if (t < S2) return clock([[0, 298], [S2, 332]], t);
  if (t < DROP) return clock([[S2, 332], [DROP, 358]], t);
  if (t < S4) return clock([[DROP, 302], [S4, 310]], t);
  return clock([[S4, 1], ...READS.map((f, i) => [RD[i].at - FLY, f]), [S5, 398], [S5 + 5, 400]], t);
};

/** The episode's page in the panel, at the panel's width, and the best pick's place on it. */
const shotOf = (ep: Ep) => {
  const s = PW / ep.panel.w, b = ep.panel.box;
  return {h: ep.panel.h * s, x: b.x * s, y: HEAD_H + b.y * s, w: b.w * s, bh: b.h * s};
};

const Panel: React.FC<{ep: Ep; act: number; open: number; page: number; prev: number; mix: number; children?: React.ReactNode}> = ({ep, act, open, page, prev, mix, children}) => (
  <div style={{position: 'absolute', left: PX, top: (1 - open) * 90, width: PW, height: GH, borderRadius: `${PR}px ${PR}px 0 0`, overflow: 'hidden', background: '#0B1238', opacity: clamp(open * 1.8), boxShadow: '0 0 0 2px rgba(255,255,255,0.12), -40px 0 90px rgba(0,0,0,0.6)'}}>
    <div style={{position: 'absolute', left: 0, top: 0, width: PW, height: HEAD_H, background: '#0D1536'}}>
      <div style={{position: 'absolute', left: PW / 2 - 34, top: 9, width: 68, height: 7, borderRadius: 4, background: 'rgba(255,255,255,0.25)'}} />
      <Img src={staticFile(NOVA)} style={{position: 'absolute', left: 22, top: 20, width: 38, height: 38, borderRadius: 19}} />
      <div style={{position: 'absolute', left: 72, top: 22, fontFamily: BODY, fontSize: 28, color: WHITE}}>BrawlZone</div>
      <div style={{position: 'absolute', right: 26, top: 16, fontFamily: BODY, fontSize: 36, color: 'rgba(255,255,255,0.6)'}}>×</div>
    </div>
    {act === 3 ? (
      <Img src={staticFile(ep.panel.img)} style={{position: 'absolute', left: 0, top: HEAD_H, width: PW, height: shotOf(ep).h}} />
    ) : (
      <>
        <Img src={staticFile(`p/s${String(prev).padStart(2, '0')}.png`)} style={{position: 'absolute', left: 0, top: HEAD_H, width: PW, height: 930 * PS}} />
        {page !== prev && <Img src={staticFile(`p/s${String(page).padStart(2, '0')}.png`)} style={{position: 'absolute', left: 0, top: HEAD_H, width: PW, height: 930 * PS, opacity: mix}} />}
      </>
    )}
    {children}
  </div>
);

/** The game with the bubble, and the panel when it is open. Everything inside is in recording pixels. */
const World: React.FC<{ep: Ep; t: number; k: number}> = ({ep, t, k}) => {
  const f = frameAt(t), act = t < DROP ? 1 : t < S4 ? 3 : 4;
  const tap = punch(t - DROP, 0.4), open = act === 3 ? outExpo(clamp((t - DROP - 0.06) / 0.32)) : act === 4 ? 1 : 0;
  const page = RD.reduce((n, r, i) => (t >= r.at ? i + 1 : n), 0);
  const since = act === 4 && page > 0 ? t - RD[page - 1].at : 9, prev = act === 4 && page > 0 && since < 0.12 ? page - 1 : page;
  const sw = 1 / k;
  const gold = clamp((t - 14.05) / 0.25) * (act === 3 ? 1 : act === 4 ? 0.55 : 0), ring = t - 13.15, b = shotOf(ep);
  return (
    <div style={{position: 'absolute', left: 0, top: 0, width: GW, height: GH, overflow: 'hidden', background: '#000'}}>
      <Img src={staticFile(`g/f${pad(clamp(Math.round(f), 1, 400))}.jpg`)} style={{position: 'absolute', left: 0, top: 0, width: GW, height: GH}} />
      {/* the bubble, cut from the owner's own recording */}
      <div style={{position: 'absolute', left: BUB.x - BUB.r, top: BUB.y - BUB.r, width: 2 * BUB.r, height: 2 * BUB.r, borderRadius: BUB.r, overflow: 'hidden', transform: `scale(${1 + 0.22 * tap})`, boxShadow: `0 0 ${30 + 60 * tap}px rgba(255,198,46,${0.35 + 0.6 * tap})`}}>
        <Img src={staticFile('game/0210.webp')} style={{position: 'absolute', left: BUB.r - BUB.x, top: BUB.r - BUB.y, width: 1616, height: 720}} />
      </div>
      {act === 3 && t - DROP < 0.6 && [0, 0.12].map((d, i) => {
        const u = clamp((t - DROP - d) / 0.5);
        return u > 0 && u < 1 ? <div key={i} style={{position: 'absolute', left: BUB.x - 60 - 120 * u, top: BUB.y - 60 - 120 * u, width: 120 + 240 * u, height: 120 + 240 * u, borderRadius: '50%', border: `${10 * sw}px solid rgba(255,255,255,${1 - u})`}} /> : null;
      })}
      {/* what the reader just read, ringed on the game */}
      {act === 4 && RD.map((r, i) => {
        const s = t - (r.at - FLY), q = s < 0 || s > 0.9 ? 0 : 1 - clamp((s - 0.45) / 0.45);
        return q > 0 ? r.game.map(([x, y], j) => (r.wide
          ? <div key={`${i}-${j}`} style={{position: 'absolute', left: x - 172, top: y - 40, width: 344, height: 80, borderRadius: 16, border: `${8 * sw}px solid ${MINT}`, boxShadow: `0 0 ${24 * sw}px ${MINT}`, opacity: q}} />
          : <div key={`${i}-${j}`} style={{position: 'absolute', left: x - 44, top: y - 44, width: 88, height: 88, borderRadius: 44, border: `${8 * sw}px solid ${MINT}`, boxShadow: `0 0 ${24 * sw}px ${MINT}`, opacity: q, transform: `scale(${1 + 0.5 * (1 - outExpo(clamp(s / 0.25)))})`}} />)) : null;
      })}
      {open > 0 && (
        <Panel ep={ep} act={act} open={open} page={page} prev={prev} mix={clamp(since / 0.12)}>
          {act === 4 && page > 0 && since < 0.55 && RD[page - 1].slot.map(([x, y], j) => (
            <div key={j} style={{position: 'absolute', left: x - PX - 36, top: y - 36, width: 72, height: 72, borderRadius: 18, border: `${7 * sw}px solid ${MINT}`, boxShadow: `0 0 ${22 * sw}px ${MINT}`, opacity: 1 - since / 0.55, transform: `scale(${1 + 0.35 * since})`}} />
          ))}
          {/* the panel's own best pick on this map, ringed */}
          {act === 3 && ring > 0 && (
            <>
              <div style={{position: 'absolute', left: b.x - 7, top: b.y - 7, width: b.w + 14, height: b.bh + 14, borderRadius: 22, border: `${6 * sw}px solid ${GOLD}`, boxShadow: `0 0 ${30 * sw}px ${GOLD}`, transform: `scale(${1 + 0.18 * (1 - outExpo(clamp(ring / 0.3)))})`}} />
              {/* on the ring's top edge, at its right end: between the row's text and the line above it */}
              <div style={{position: 'absolute', left: b.x, top: b.y - 23, width: b.w - 18, display: 'flex', justifyContent: 'flex-end', opacity: clamp(ring / 0.15)}}>
                <div style={{padding: '4px 16px 3px', fontFamily: HEAD, fontSize: 22, color: INK, background: GOLD, borderRadius: 10, whiteSpace: 'nowrap', boxShadow: '0 4px 12px rgba(0,0,0,0.55)'}}>{ep.panel.tag}</div>
              </div>
            </>
          )}
        </Panel>
      )}
      {gold > 0 && <div style={{position: 'absolute', left: PX - 6, top: -6, width: PW + 12, height: GH + 12, borderRadius: PR + 6, border: `${6 * sw}px solid ${GOLD}`, boxShadow: `0 0 ${50 * sw}px rgba(255,198,46,0.8), inset 0 0 ${30 * sw}px rgba(255,198,46,0.35)`, opacity: gold}} />}
      {/* the reads flying from the game into the panel */}
      {act === 4 && (
        <svg width={GW} height={GH} style={{position: 'absolute', left: 0, top: 0}}>
          {RD.map((r, i) => r.game.map(([gx, gy], j) => {
            const s = (t - (r.at - FLY)) / FLY;
            if (s < 0 || s > 1.8) return null;
            const [bx, by] = r.slot[j], head = outExpo(clamp(s)), tail = clamp((s - 0.35) / 1.2);
            const hx = lerp(gx, bx, head), hy = lerp(gy, by, head), tx = lerp(gx, bx, tail), ty = lerp(gy, by, tail);
            return (
              <g key={`${i}-${j}`} opacity={1 - clamp((s - 1.2) / 0.6)}>
                <line x1={tx} y1={ty} x2={hx} y2={hy} stroke={MINT} strokeWidth={30 * sw} strokeLinecap="round" opacity={0.2} />
                <line x1={tx} y1={ty} x2={hx} y2={hy} stroke={MINT} strokeWidth={13 * sw} strokeLinecap="round" opacity={0.5} />
                <line x1={tx} y1={ty} x2={hx} y2={hy} stroke="#F2FFFB" strokeWidth={5 * sw} strokeLinecap="round" />
                {s < 1 && <circle cx={hx} cy={hy} r={15 * sw} fill="#FFFFFF" />}
              </g>
            );
          }))}
        </svg>
      )}
    </div>
  );
};

// ------------------------------------------------------------------ the camera
type Cam = {by: number; h: number; k: number; cx: number; cy: number};
const cams = (ep: Ep): [number, Cam][] => {
  const b = shotOf(ep), rx = PX + b.x + b.w / 2, ry = b.y + b.bh / 2;
  return [
    [0, {by: 1010, h: 1083, k: 1.62, cx: 337, cy: 361}],
    [S2 - 0.05, {by: 1010, h: 1083, k: 1.72, cx: 320, cy: 330}],
    [S2 + 0.6, {by: 1000, h: 1000, k: 1.62, cx: 345, cy: 352}],
    [DROP - 0.02, {by: 1000, h: 1000, k: 1.95, cx: 330, cy: 340}],
    [DROP, {by: 1080, h: 600, k: 0.74, cx: 810, cy: 361}],
    [12.4, {by: 1080, h: 600, k: 0.76, cx: 820, cy: 361}],
    // close on the best pick the panel shows, its row and the map line above it
    [12.9, {by: 1080, h: 760, k: 1.5, cx: rx + 120, cy: ry - 20}],
    [13.95, {by: 1080, h: 760, k: 1.56, cx: rx + 120, cy: ry - 15}],
    [14.5, {by: 1080, h: 541, k: 0.667, cx: 810, cy: 361}],
    [S4 - 0.02, {by: 1080, h: 560, k: 0.7, cx: 810, cy: 361}],
    [S4, {by: 990, h: 534, k: 0.74, cx: 790, cy: 361}],
    [S5, {by: 990, h: 560, k: 0.77, cx: 800, cy: 361}],
    [S5 + 1, {by: 990, h: 560, k: 0.79, cx: 800, cy: 361}],
  ];
};
const camAt = (keys: [number, Cam][], t: number): Cam => {
  if (t <= keys[0][0]) return keys[0][1];
  for (let i = 1; i < keys.length; i++) {
    if (t < keys[i][0]) {
      const [t0, a] = keys[i - 1], [t1, b] = keys[i], u = io(clamp((t - t0) / (t1 - t0)));
      return {by: lerp(a.by, b.by, u), h: lerp(a.h, b.h, u), k: lerp(a.k, b.k, u), cx: lerp(a.cx, b.cx, u), cy: lerp(a.cy, b.cy, u)};
    }
  }
  return keys[keys.length - 1][1];
};

const View: React.FC<{ep: Ep; t: number; c: Cam; bump?: number; dim?: number; o?: number; edge?: string}> = ({ep, t, c, bump = 0, dim = 0, o = 1, edge = 'rgba(255,255,255,0.14)'}) => {
  const k = c.k * (1 + bump), h = Math.min(c.h, GH * c.k), sw = W / k, sh = h / k;
  const cx = sw >= GW ? GW / 2 : clamp(c.cx, sw / 2, GW - sw / 2), cy = sh >= GH ? GH / 2 : clamp(c.cy, sh / 2, GH - sh / 2);
  return (
    <div style={{position: 'absolute', left: 0, top: c.by - h / 2, width: W, height: h, overflow: 'hidden', opacity: o, boxShadow: '0 30px 90px rgba(0,0,0,0.75)', borderTop: `2px solid ${edge}`, borderBottom: `2px solid ${edge}`}}>
      <div style={{position: 'absolute', left: 0, top: 0, width: GW, height: GH, transformOrigin: '0 0', transform: `translate(${W / 2 - cx * k}px, ${h / 2 - cy * k}px) scale(${k})`}}>
        <World ep={ep} t={t} k={k} />
      </div>
      {dim > 0 && <div style={{position: 'absolute', inset: 0, background: `rgba(5,6,26,${dim})`}} />}
    </div>
  );
};
const Band: React.FC<{ep: Ep; t: number; c: Cam}> = ({ep, t, c}) => {
  const bump = t >= DROP && t < S5 ? 0.012 * punch(((t - DROP) % SPB), 0.2) : 0;
  // darker while the map and the numbers are up
  const dim = t > S2 && t < DROP ? Math.max(clamp((t - S2) / 0.3) * 0.55, clamp((t - (ep.t.trapNum - 0.3)) / 0.3) * 0.72) : 0, gone = clamp((t - S5) / 0.35);
  return gone >= 1 ? null : <View ep={ep} t={t} c={c} bump={bump} dim={dim} o={1 - gone} />;
};
/** Act 4: the panel's ban and pick rows, close, as the reader fills them. */
const Zoom: React.FC<{ep: Ep; t: number}> = ({ep, t}) => {
  const s = t - (S4 + 0.35), gone = clamp((t - (S5 - 0.1)) / 0.25);
  if (s < 0 || gone >= 1) return null;
  const k = spring(s, 14, 0.75);
  return (
    <div style={{position: 'absolute', inset: 0, opacity: clamp(s / 0.2) * (1 - gone), transform: `translateY(${(1 - k) * 60}px)`}}>
      <View ep={ep} t={t} c={{by: 1420, h: 300, k: 1.75, cx: 998, cy: 594}} edge={MINT} />
    </div>
  );
};

// ------------------------------------------------------------------ the map
/** Act 2: where, before the numbers: the map's layout, its mode and name. */
const MapCard: React.FC<{ep: Ep; t: number}> = ({ep, t}) => {
  const s = t - (S2 + 0.15), out = clamp((t - (ep.t.trap - 0.3)) / 0.3);
  if (s < 0 || out >= 1) return null;
  const k = spring(s, 12, 0.62), drift = Math.sin(t * 1.3) * 1.2;
  return (
    <div style={{position: 'absolute', left: 0, right: 0, top: 590, height: 840, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', gap: 34,
      opacity: clamp(s / 0.12) * (1 - out), transform: `translateY(${(1 - k) * 170 - out * 120}px) scale(${(0.82 + 0.18 * k) * (1 - 0.15 * out)}) rotate(${-3 + 3 * k + drift}deg)`}}>
      {ep.mapImg && (
        <div style={{width: 600, height: 600, borderRadius: 34, overflow: 'hidden', background: '#10163C', border: `7px solid ${ep.color}`, boxShadow: `0 0 80px ${ep.color}88, 0 34px 70px rgba(0,0,0,0.65)`, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
          <Img src={staticFile(ep.mapImg)} style={{maxWidth: '100%', maxHeight: '100%', objectFit: 'contain'}} />
        </div>
      )}
      <div style={{display: 'flex', alignItems: 'center', gap: 16, padding: '12px 34px 12px 16px', borderRadius: 48, background: 'rgba(8,10,36,0.92)', border: `3px solid ${ep.color}`, fontFamily: BODY, fontSize: 50, color: WHITE, whiteSpace: 'nowrap'}}>
        {ep.modeIcon ? <Img src={staticFile(ep.modeIcon)} style={{width: 66, height: 66, objectFit: 'contain'}} /> : null}
        {ep.mapName}
      </div>
    </div>
  );
};

// ------------------------------------------------------------------ words
type Chunk = {t?: string; img?: string; at: number; c?: string; br?: boolean};
const Word: React.FC<{text?: string; img?: string; size: number; color: string; s: number}> = ({text, img, size, color, s}) => {
  const k = 1 + 0.32 * (1 - outExpo(clamp(s / 0.24)));
  const base: React.CSSProperties = {fontFamily: HEAD, fontSize: size, lineHeight: 1.05, whiteSpace: 'pre'};
  return (
    <span style={{position: 'relative', display: 'inline-block', transform: `scale(${k})`, opacity: clamp(s / 0.05), visibility: s < 0 ? 'hidden' : 'visible'}}>
      {img ? <Img src={staticFile(img)} style={{height: size * 1.15, verticalAlign: 'middle', filter: 'drop-shadow(0 6px 10px rgba(0,0,0,0.6))'}} /> : (
        <>
          <span style={{...base, position: 'absolute', left: 0, top: 0, color: INK, WebkitTextStroke: `${size * 0.17}px ${INK}`, textShadow: `0 ${size * 0.08}px 0 ${INK}, 0 ${size * 0.12}px ${size * 0.4}px rgba(0,0,0,0.6)`}}>{text}</span>
          <span style={{...base, position: 'relative', color}}>{text}</span>
        </>
      )}
    </span>
  );
};
const Say: React.FC<{t: number; chunks: Chunk[]; out: number; y: number; size: number; shake?: number}> = ({t, chunks, out, y, size, shake = 0}) => {
  if (t < chunks[0].at || t >= out) return null;
  const lines: Chunk[][] = [];
  chunks.forEach((c, i) => (i === 0 || c.br ? lines.push([c]) : lines[lines.length - 1].push(c)));
  const lh = size * 1.12, top = y - (lines.length * lh) / 2;
  return (
    <div style={{position: 'absolute', left: 0, right: 0, top, opacity: clamp((out - t) / 0.08), transform: `translate(${shake * Math.sin(t * 90) * 8}px, 0) scale(${1 + shake * 0.05})`}}>
      {lines.map((ln, i) => (
        <div key={i} style={{height: lh, display: 'flex', justifyContent: 'center', alignItems: 'center', gap: size * 0.26}}>
          {ln.map((c, j) => <Word key={j} text={c.t} img={c.img} size={size} color={c.c ?? WHITE} s={t - c.at} />)}
        </div>
      ))}
    </div>
  );
};

// ------------------------------------------------------------------ the numbers
const Stat: React.FC<{t: number; at: number; numAt: number; x: number; b: Brawler; color: string}> = ({t, at, numAt, x, b, color}) => {
  const s = t - at, out = clamp((t - (DROP - 0.12)) / 0.12);
  if (s < 0 || out >= 1) return null;
  const k = spring(s, 13, 0.62), n = t - numAt, nk = n < 0 ? 0 : 1 + 0.45 * (1 - outExpo(clamp(n / 0.3)));
  return (
    <div style={{position: 'absolute', left: x, top: 640, width: 470, height: 700, borderRadius: 40, background: 'linear-gradient(180deg, #1B2254 0%, #0B0F2C 100%)', border: `5px solid ${color}`, boxShadow: `0 0 70px ${color}66, 0 30px 60px rgba(0,0,0,0.6)`, opacity: clamp(s / 0.1) * (1 - out), transform: `translateY(${(1 - k) * 160}px) scale(${0.9 + 0.1 * k})`}}>
      <div style={{position: 'absolute', left: 85, top: 40, width: 300, height: 300, borderRadius: 32, overflow: 'hidden', border: `6px solid ${color}`, background: '#10163C'}}>
        <Img src={staticFile(b.face)} style={{width: '100%', height: '100%'}} />
      </div>
      <div style={{position: 'absolute', left: 0, right: 0, top: 362, height: 84, display: 'flex', justifyContent: 'center', alignItems: 'center'}}><Word text={b.name} size={fit(b.name, 74, 420)} color={WHITE} s={9} /></div>
      {n >= 0 && <div style={{position: 'absolute', left: 0, right: 0, top: 448, display: 'flex', justifyContent: 'center', transform: `scale(${nk})`}}><Word text={b.pct} size={168} color={color} s={9} /></div>}
      {n >= 0 && <div style={{position: 'absolute', left: 0, right: 0, top: 632, textAlign: 'center', fontFamily: BODY, fontSize: 32, color: 'rgba(230,235,255,0.7)', opacity: clamp((n - 0.15) / 0.2)}}>{b.games}</div>}
    </div>
  );
};
const Pill: React.FC<{t: number; at: number; out: number; y: number; icon?: string | null; text: string; dot?: string}> = ({t, at, out, y, icon, text, dot}) => {
  const s = t - at;
  if (s < 0 || t >= out) return null;
  const k = spring(s, 14, 0.7);
  return (
    <div style={{position: 'absolute', left: 0, right: 0, top: y, display: 'flex', justifyContent: 'center', opacity: clamp(s / 0.12) * clamp((out - t) / 0.12), transform: `scale(${0.85 + 0.15 * k})`}}>
      <div style={{display: 'flex', alignItems: 'center', gap: 14, padding: '10px 30px 10px 16px', borderRadius: 44, background: 'rgba(8,10,36,0.9)', border: '2px solid rgba(255,255,255,0.18)', fontFamily: BODY, fontSize: 40, color: WHITE, whiteSpace: 'nowrap'}}>
        {icon ? <Img src={staticFile(icon)} style={{width: 58, height: 58}} /> : <div style={{width: 16, height: 16, borderRadius: 8, marginLeft: 8, background: dot ?? GOLD, boxShadow: `0 0 12px ${dot ?? GOLD}`}} />}
        {text}
      </div>
    </div>
  );
};

/** What the reader has filled in so far. */
const Checks: React.FC<{t: number; y: number}> = ({t, y}) => {
  const items: [string, number][] = [['Map', RD[0].at], ['Bans', RD[1].at], ['Team', RD[3].at], ['Your pick', RD[6].at]];
  const s = t - (RD[0].at - 0.5), gone = clamp((t - (S5 - 0.1)) / 0.2);
  if (s < 0 || gone >= 1) return null;
  return (
    <div style={{position: 'absolute', left: 0, right: 0, top: y, display: 'flex', justifyContent: 'center', gap: 16, opacity: clamp(s / 0.2) * (1 - gone)}}>
      {items.map(([label, a]) => {
        const on = t >= a, k = punch(t - a, 0.3);
        return (
          <div key={label} style={{display: 'flex', alignItems: 'center', gap: 10, padding: '10px 22px 10px 14px', borderRadius: 30, background: on ? 'rgba(61,245,200,0.16)' : 'rgba(255,255,255,0.06)', border: `2px solid ${on ? MINT : 'rgba(255,255,255,0.18)'}`, fontFamily: BODY, fontSize: 38, color: on ? WHITE : 'rgba(255,255,255,0.45)', transform: `scale(${1 + 0.14 * k})`}}>
            <div style={{width: 32, height: 32, borderRadius: 16, background: on ? MINT : 'transparent', border: on ? 'none' : '2px solid rgba(255,255,255,0.3)', display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
              {on && <svg width={19} height={15} viewBox="0 0 18 14"><path d="M2 7 L7 12 L16 2" stroke="#04051A" strokeWidth={3.4} fill="none" strokeLinecap="round" strokeLinejoin="round" /></svg>}
            </div>
            {label}
          </div>
        );
      })}
    </div>
  );
};

// ------------------------------------------------------------------ the end
const TheEnd: React.FC<{t: number; ring: RingArt}> = ({t, ring}) => {
  const s = t - S5;
  if (s < 0) return null;
  const pop = spring(s - 0.15, 12, 0.55), pill = spring(s - 1.55, 14, 0.6), shine = clamp((s - 2.2) / 0.8);
  return (
    <>
      <div style={{position: 'absolute', left: 540 - 520, top: 820 - 520, width: 1040, height: 1040, borderRadius: '50%', background: 'radial-gradient(closest-side, rgba(255,150,40,0.4), rgba(255,150,40,0))', opacity: clamp(s / 0.4)}} />
      <Rays x={540} y={820} t={s - 0.15} n={24} r0={230} r1={700} color={GOLD} w={12} />
      <Bubble ring={ring} icon={NOVA} x={540} y={820} d={300} t={t} s={pop} rot={0} />
      <div style={{position: 'absolute', left: 0, right: 0, top: 1060, display: 'flex', justifyContent: 'center'}}><Word text="BrawlZone" size={132} color={WHITE} s={s - 0.45} /></div>
      <div style={{position: 'absolute', left: 0, right: 0, top: 1200, display: 'flex', justifyContent: 'center'}}><Word text="Bubble" size={132} color={GOLD} s={s - 0.6} /></div>
      <div style={{position: 'absolute', left: 540 - 330, top: 1390, width: 660, height: 124, borderRadius: 62, background: WHITE, boxShadow: '0 12px 0 #8f9bd3, 0 30px 60px rgba(0,0,0,0.45)', transform: `scale(${pill})`, display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 20, overflow: 'hidden', fontFamily: HEAD, fontSize: 54, color: VOID}}>
        <svg width={40} height={46} viewBox="0 0 40 46"><path d="M4 3 L37 23 L4 43 Z" fill={VOID} /></svg>
        Free on Google Play
        <div style={{position: 'absolute', top: -20, bottom: -20, width: 110, left: `${lerp(-30, 130, shine)}%`, transform: 'rotate(18deg)', background: 'linear-gradient(90deg, rgba(255,255,255,0), rgba(255,226,140,0.9), rgba(255,255,255,0))'}} />
      </div>
      <div style={{position: 'absolute', left: 0, right: 0, top: 1560, textAlign: 'center', fontFamily: BODY, fontSize: 44, color: MINT, opacity: clamp((s - 1.9) / 0.25)}}>Draft reader for Supporters</div>
      <div style={{position: 'absolute', left: 0, right: 0, top: 1630, textAlign: 'center', fontFamily: BODY, fontSize: 30, color: 'rgba(214,222,255,0.55)', opacity: clamp((s - 2.2) / 0.25)}}>Fan made. Not affiliated with Supercell.</div>
    </>
  );
};

// ------------------------------------------------------------------ the film
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export const Stuck: React.FC<{plan: any}> = ({plan}) => {
  const frame = useCurrentFrame(), {fps} = useVideoConfig(), t = frame / fps;
  const ep: Ep = plan.st, T = ep.t, keys = cams(ep);
  const f = clamp(frameAt(t), 1, 397), amb = `amb/r${pad(1 + 6 * Math.floor((f - 1) / 6))}.jpg`;
  const c = camAt(keys, t), bandBottom = c.by + Math.min(c.h, GH * c.k) / 2;
  const flash = Math.max(punch(t - DROP, 0.3), punch(t - S4, 0.22) * 0.5, punch(t - S5, 0.25) * 0.4);
  const red = punch(t - T.trapNum, 0.5), green = punch(t - T.bestNum, 0.5), fade = clamp((t - (plan.duration - 0.45)) / 0.45);
  const onMap = `ON ${ep.map},`, trapWins = `${ep.trap.name} WINS`, bestWins = `${ep.best.name} WINS`;
  const s3 = fit(onMap, 110), s3b = fit(trapWins, 110), s4 = fit(bestWins, 110);
  const weeks = ep.days % 7 === 0 ? `last ${ep.days / 7} weeks` : `last ${ep.days} days`;
  return (
    <div style={{position: 'absolute', inset: 0, width: W, height: H, background: VOID, overflow: 'hidden'}}>
      {/* the light of the draft, huge and soft */}
      <Img src={staticFile(amb)} style={{position: 'absolute', left: -1550, top: 0, width: 4180, height: 1920, filter: 'blur(26px)', opacity: 0.5}} />
      <div style={{position: 'absolute', inset: 0, background: 'radial-gradient(900px 1300px at 540px 1000px, rgba(5,6,26,0.25) 0%, rgba(5,6,26,0.7) 60%, rgba(5,6,26,0.96) 100%)'}} />
      <Band ep={ep} t={t} c={c} />
      <Zoom ep={ep} t={t} />
      <MapCard ep={ep} t={t} />
      {/* 1: the hook */}
      <Say t={t} chunks={[{t: 'STUCK IN', at: -1}, {t: 'RANKED?', at: -1, br: true, c: GOLD}]} out={S2} y={270} size={150} shake={punch(t - 0.15, 0.35)} />
      <Say t={t} chunks={[{t: 'YOU MIGHT BE', at: 1.06}, {t: 'LOSING THE GAME', at: 1.5, br: true}, {t: 'BEFORE IT EVEN STARTS.', at: 2.355, br: true, c: RED}]} out={S2} y={1735} size={76} />
      {/* 2: the numbers, on this map at Mythic */}
      <Say t={t} chunks={[{t: onMap, at: T.l3 + 0.03}, {t: 'AT MYTHIC', at: T.mythic, br: true}, ...(ep.league ? [{img: ep.league, at: T.mythic + 0.05}] : [])]} out={T.trap - 0.015} y={300} size={s3} />
      <Say t={t} chunks={[{t: trapWins, at: T.trap}, {t: ep.trap.pct, at: T.trapNum, br: true, c: RED}, ...(T.of ? [{t: 'OF GAMES', at: T.of}] : [])]} out={T.l4 + 0.02} y={300} size={s3b} />
      <Say t={t} chunks={[{t: bestWins, at: T.best}, {t: ep.best.pct, at: T.bestNum, br: true, c: GREEN}]} out={T.l5 + 0.03} y={300} size={s4} />
      <Say t={t} chunks={[{t: 'SAME MAP.', at: T.l5 + 0.055}, {t: 'SAME RANK.', at: T.l5 + 0.715, br: true}, {t: 'DIFFERENT PICK.', at: T.l5 + 1.54, br: true, c: GOLD}]} out={DROP} y={330} size={100} />
      <Stat t={t} at={T.trapNum - 0.12} numAt={T.trapNum} x={40} b={ep.trap} color={RED} />
      <Stat t={t} at={T.l4 - 0.02} numAt={T.bestNum} x={570} b={ep.best} color={GREEN} />
      <Pill t={t} at={T.trapNum + 0.18} out={DROP - 0.05} y={1378} icon={ep.league} text={`Mythic · ${ep.mapName} · ${weeks}`} />
      {/* 3: the bubble */}
      <Say t={t} chunks={[{t: 'BRAWLZONE BUBBLE', at: 11.5, c: GOLD}, {t: 'SHOWS THE BEST PICKS', at: 12.3, br: true}, {t: 'FOR YOUR RANK,', at: 13.15, br: true}]} out={14.03} y={300} size={92} />
      <Say t={t} chunks={[{t: 'RIGHT ON TOP', at: 14.05}, {t: 'OF YOUR GAME.', at: 14.55, br: true, c: GOLD}]} out={S4} y={330} size={112} />
      <Pill t={t} at={13.15} out={S4} y={bandBottom + 40} icon={ep.league} text="Best picks at Mythic" />
      {/* 4: it fills itself */}
      <Say t={t} chunks={[{t: 'SUPPORTERS', at: 16.43, c: GOLD}, {t: "DON'T EVEN TAP.", at: 16.95, br: true}]} out={17.96} y={320} size={112} />
      <Say t={t} chunks={[{t: 'IT READS', at: 17.975, c: MINT}, {t: 'YOUR DRAFT,', at: 18.4, br: true, c: MINT}, {t: 'AND FILLS IT IN.', at: 18.99, br: true}]} out={S5} y={330} size={100} />
      <Checks t={t} y={1600} />
      {/* 5: the end */}
      <TheEnd t={t} ring={plan.ring} />
      <Say t={t} chunks={[{t: 'STOP LOSING', at: 22.5}, {t: 'IN THE DRAFT.', at: 22.79, br: true, c: GOLD}]} out={plan.duration + 1} y={330} size={120} />
      {/* hits, grain, fade */}
      <div style={{position: 'absolute', inset: 0, boxShadow: `inset 0 0 220px rgba(255,59,92,${0.75 * red})`}} />
      <div style={{position: 'absolute', inset: 0, boxShadow: `inset 0 0 220px rgba(53,240,142,${0.6 * green})`}} />
      <div style={{position: 'absolute', inset: 0, background: WHITE, opacity: flash * 0.75}} />
      <Img src={staticFile(`grain/g${frame % 4}.png`)} style={{position: 'absolute', inset: 0, width: W, height: H, opacity: 0.5}} />
      <div style={{position: 'absolute', inset: 0, background: '#000', opacity: fade}} />
    </div>
  );
};
