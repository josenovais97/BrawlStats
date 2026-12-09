// BrawlZone Bubble, what's new (2026-12-09, owner: "a video on the new
// features for the bubble app, from this version and the previous ones...
// really nice and pro"). 1.46 to 1.48: the bubble catching fire and freezing,
// the streak card, friends on fire, cheers, the feed, races, nemesis and the
// daily puzzle, daily gifts and rings; then the draft help it always had.
// The app is the real one, filmed on an emulator in film mode: made-up
// players (deploy/app-footage/film.py), the bubble over a still game scene.
// Same kit as the app film (FilmKit.tsx): a studio, a phone with a body,
// cards lifted off the glass; times in thirtieths of a second.
import React from 'react';
import {AbsoluteFill, Img, OffthreadVideo, Sequence, random, staticFile, useVideoConfig} from 'remotion';
import {BODY, HEAD, INK, Plan, W, alpha, clamp, mix, outCubic} from './theme';
import {APP, CX, Device, Flash, GOLD, Glow, Lift, Orb, P, Piece, Pill, RINGS, Say, Shock, Sparks, Studio, Touch, ease, hit, inOut, knock, lerp, sp} from './FilmKit';
import {Shot} from './AppFilm';

// the 1.47 and 1.48 rings (app Rings.kt)
RINGS.sunrise = ['#FF6B5C', '#FFC53D', '#FFF1C2', '#FF8AC8', '#8A7CFF', '#FF6B5C'];
RINGS.supporter = ['#FFE9A8', '#FFC53D', '#B8860B', '#FFF6D8', '#FFC53D', '#8A5A00', '#FFE08A', '#FFE9A8'];
RINGS.prism = ['#FFFFFF', '#FF9AE8', '#9AF0FF', '#FFFFFF', '#FFF39A', '#B79AFF', '#FFFFFF'];

const FIRE = '#FF7A1A', ICE = '#7FDcff';
const PW = 540, PH = 1200; // the phone upright: 1080 x 2400 at a half
const LW = 1000, LH = 450; // on its side: 2400 x 1080

const file = (plan: any, f: string) => staticFile(plan.film.dir + f);
const still = (plan: any, name: string) => file(plan, plan.film.shots[name]);
const cut = (plan: any, name: string) => { const c = plan.film.cuts?.[name]; return c ? {src: still(plan, c.src), iw: c.iw, box: c.box} : null; };
const face = (plan: any, who: string) => file(plan, plan.film.faces[who]);

/** A screen recording, from `from` seconds into it. */
const Clip: React.FC<{plan: any; name: string; w: number; from?: number; rate?: number}> = ({plan, name, w, from, rate = 1}) => {
  const {fps} = useVideoConfig();
  const c = plan.film.clips?.[name];
  if (!c) return null;
  return <OffthreadVideo src={file(plan, c.src)} trimBefore={Math.max(0, Math.round((from ?? c.at ?? 0) * fps))} playbackRate={rate} muted
    style={{position: 'absolute', left: 0, top: 0, width: w, height: (w * c.h) / c.w}} />;
};
const Still: React.FC<{plan: any; name: string; w: number; y?: number}> = ({plan, name, w, y = 0}) =>
  <Img src={still(plan, name)} style={{position: 'absolute', left: 0, top: -y, width: w}} />;

/** Where the bubble is on the phone on its side, from the phone's centre (screen pixels). */
const bubbleAt = (plan: any) => {
  const [x, y, d] = plan.film.bubble;
  return {x: (x * LW) / 2400 - LW / 2, y: (y * LH) / 1080 - LH / 2, d: (d * LW) / 2400};
};

/** Embers or snow drifting off a point. */
const Drift: React.FC<{x: number; y: number; t: number; on: number; color: string; up?: boolean; n?: number; spread?: number}> = ({x, y, t, on, color, up = true, n = 26, spread = 120}) => {
  if (on <= 0) return null;
  return (
    <>
      {[...Array(n).keys()].map((i) => {
        const r = random(`dr${i}`), life = 1.1 + r * 1.2;
        const u = ((t + random(`do${i}`) * 3) % life) / life;
        const dx = (random(`dx${i}`) - 0.5) * spread * 2 + 18 * Math.sin(t * 3 + i);
        const dy = (up ? -1 : 1) * (40 + 260 * u) * (0.6 + r * 0.6);
        const s = (up ? 10 : 9) * (1 - u * 0.7) * (0.5 + random(`ds${i}`));
        return <div key={i} style={{position: 'absolute', left: x + dx - s / 2, top: y + dy - s / 2, width: s, height: s, borderRadius: '50%',
          background: i % 4 ? color : '#fff', opacity: on * (1 - u) * 0.9, boxShadow: `0 0 ${s * 1.6}px ${alpha(color, 0.8)}`}} />;
      })}
    </>
  );
};

/** A chip: the result of one game. */
const Chip: React.FC<{x: number; y: number; k: number; text: string; color: string; lit?: number}> = ({x, y, k, text, color, lit = 0}) => (
  <div style={{position: 'absolute', left: x, top: y, transform: `translate(-50%,-50%) scale(${sp(k * 16, 12, 0.7)}) rotate(${(1 - clamp(k * 3)) * -14}deg)`, opacity: clamp(k * 6),
    padding: '18px 34px 22px', borderRadius: 26, background: `linear-gradient(180deg, ${mix(color, FIRE, lit)}, ${mix(mix(color, '#000', 0.35), '#b8360a', lit)})`,
    boxShadow: `0 0 0 6px ${INK}, 0 0 0 10px rgba(255,255,255,0.18), 0 18px 40px rgba(0,0,0,0.5), 0 0 ${70 * lit}px ${alpha(FIRE, 0.8 * lit)}`,
    fontFamily: HEAD, fontSize: 64, color: '#fff', WebkitTextStroke: `8px ${INK}`, paintOrder: 'stroke fill', whiteSpace: 'nowrap'}}>{text}</div>
);

// ------------------------------------------------------------- the match, drawn
/** Six brawlers in a match, over the filmed game scene (Fan Kit art; screen pixels of the phone on its side). */
const SPOT = [[200, 150], [300, 300], [150, 360], [600, 120], [700, 260], [560, 360]];
const Match: React.FC<{plan: any; t: number; on?: number}> = ({plan, t, on = 1}) => {
  if (on <= 0) return null;
  const all = [...plan.blue, ...plan.red];
  const at = (i: number) => [SPOT[i][0] + 46 * Math.sin(t * 1.1 + i * 1.9), SPOT[i][1] + 26 * Math.cos(t * 0.9 + i * 1.3)];
  return (
    <AbsoluteFill style={{opacity: on}}>
      {[0, 1, 2, 3].map((n) => {
        const from = (n * 2 + Math.floor(t * 0.9 + n * 0.37)) % 6, to = (from + 3) % 6, ph = (t * 0.9 + n * 0.37) % 1;
        const [x0, y0] = at(from), [x1, y1] = at(to);
        const a = (Math.atan2(y1 - y0, x1 - x0) * 180) / Math.PI;
        return <div key={n} style={{position: 'absolute', left: x0 + (x1 - x0) * ph - 22, top: y0 - 34 + (y1 - y0) * ph, width: 44, height: 8, borderRadius: 4, transform: `rotate(${a}deg)`,
          background: `linear-gradient(90deg, rgba(0,0,0,0), ${from < 3 ? '#9fd4ff' : '#ffb08a'})`}} />;
      })}
      {all.map((b: any, i: number) => {
        const [x, y] = at(i);
        return (
          <div key={i} style={{position: 'absolute', left: x, top: y, transform: 'translate(-50%,-100%)'}}>
            <div style={{position: 'absolute', left: '50%', bottom: -6, width: 54, height: 20, transform: 'translateX(-50%)', borderRadius: '50%', border: `4px solid ${i < 3 ? '#3c8cff' : '#ff4a4a'}`, background: 'rgba(0,0,0,0.25)'}} />
            <div style={{position: 'absolute', left: '50%', top: -12, width: 46, height: 7, transform: 'translateX(-50%)', borderRadius: 4, background: '#111', boxShadow: '0 0 0 2px #111'}}>
              <div style={{width: `${60 + 40 * Math.abs(Math.sin(t * 0.7 + i))}%`, height: '100%', borderRadius: 4, background: i < 3 ? '#5bd36b' : '#ff5a5a'}} />
            </div>
            <Img src={staticFile(b.art)} style={{height: 70, transform: i < 3 ? 'none' : 'scaleX(-1)'}} />
          </div>
        );
      })}
    </AbsoluteFill>
  );
};

/** The draft, drawn: three a side locking in, the pool below, the bubble at the edge. */
const PNW = 503;
const Draft: React.FC<{plan: any; seg: any; frame: number; t: number; spb: number}> = ({plan, seg, frame, t, spb}) => {
  // blue's first is in already; then red, red, blue, blue on the beat; red's last still to come
  const order: [number, number][] = [[1, 0], [1, 1], [0, 1], [0, 2]];
  const lockAt = (side: number, i: number) => {
    if (side === 0 && i === 0) return -99;
    const n = order.findIndex(([s, k]) => s === side && k === i);
    return n < 0 ? 1e9 : hit(seg, n + 1, spb);
  };
  const slot = (side: number, i: number) => {
    const b = side ? plan.red[i] : plan.blue[i];
    const k = sp(frame - lockAt(side, i), 10, 0.55);
    const x = side ? LW - 70 - 118 : 70, y = 64 + i * 122;
    const col = side ? '#ff4a5e' : '#3c8cff';
    return (
      <div key={`${side}${i}`} style={{position: 'absolute', left: x, top: y, width: 108, height: 108, borderRadius: 18, overflow: 'hidden',
        background: k > 0.02 ? col : 'rgba(255,255,255,0.06)', boxShadow: `0 0 0 4px ${INK}, 0 0 0 ${k > 0.02 ? 7 : 5}px ${k > 0.02 ? col : 'rgba(255,255,255,0.18)'}, 0 0 ${30 * k}px ${alpha(col, 0.7 * k)}`}}>
        {k > 0.02 ? <Img src={staticFile(b.face)} style={{width: 108, height: 108, transform: `scale(${1.6 - 0.6 * Math.min(1, k)})`, opacity: clamp(k * 2)}} />
          : <div style={{width: '100%', height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: HEAD, fontSize: 52, color: 'rgba(255,255,255,0.35)', transform: `scale(${1 + 0.06 * Math.sin(t * 6)})`}}>?</div>}
      </div>
    );
  };
  const hover = Math.floor(t * 2.2) % plan.pool.length;
  return (
    <AbsoluteFill style={{background: 'linear-gradient(180deg, #16245c, #0a1233)', overflow: 'hidden'}}>
      <Img src={staticFile(plan.map)} style={{position: 'absolute', left: LW / 2 - 140, top: 40, width: 280, opacity: 0.55, borderRadius: 18, transform: 'perspective(600px) rotateX(28deg)'}} />
      <div style={{position: 'absolute', left: 0, width: LW, top: 18, textAlign: 'center', fontFamily: HEAD, fontSize: 30, color: '#fff', letterSpacing: 2, WebkitTextStroke: `5px ${INK}`, paintOrder: 'stroke fill'}}>PICK YOUR BRAWLER</div>
      <div style={{position: 'absolute', left: LW / 2 - 36, top: 150, width: 72, height: 72, borderRadius: '50%', background: INK, boxShadow: `0 0 0 5px ${GOLD}`, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: HEAD, fontSize: 38, color: '#fff'}}>{Math.max(1, 15 - Math.floor(frame / 30))}</div>
      {[0, 1, 2].map((i) => slot(0, i))}
      {[0, 1, 2].map((i) => slot(1, i))}
      <div style={{position: 'absolute', left: LW / 2 - 4.5 * 62, top: 352, display: 'flex', gap: 10}}>
        {plan.pool.map((b: any, i: number) => (
          <Img key={i} src={staticFile(b.face)} style={{width: 52, height: 52, borderRadius: 10, boxShadow: `0 0 0 3px ${INK}, 0 0 0 ${i === hover ? 6 : 4}px ${i === hover ? GOLD : 'rgba(255,255,255,0.2)'}`, transform: `translateY(${i === hover ? -6 : 0}px)`}} />
        ))}
      </div>
    </AbsoluteFill>
  );
};

/** The opening: NEW, the draft, a tap on the bubble and the panel slides in. */
const Intro: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const slam = hit(seg, 0, spb), tap = hit(seg, 5, spb), open = hit(seg, 6, spb), out = hit(seg, 7, spb);
  const drop = sp(frame + 4, 16, 0.55);
  const k = sp(frame - open, 15, 0.6);
  const push = inOut((frame - open - 4) / 24);
  const go = inOut((frame - out) / 14);
  const y0 = 1180;
  const bx = LW - 34, by = 206;
  const stamp = sp(frame - slam - 6, 12, 0.5);
  return (
    <AbsoluteFill>
      <Studio color={mix(GOLD, '#3D7BFF', clamp(k))} t={t} cy={y0} floor={1560} />
      <AbsoluteFill style={{transform: `translate(${knock(frame - slam - 2) * 10}px, ${knock(frame - slam - 3) * 16}px)`}}>
        <Device w={LW} h={LH} y={y0 - 600 * (1 - Math.min(1, drop))} s={(0.9 + 0.1 * Math.min(1.05, drop)) * (1 + 0.32 * push) * (1 + 0.5 * go)} rx={lerp(30, 6, clamp(drop)) * (1 - push)} ry={lerp(-26, -6, clamp(drop)) * (1 - push) + 6 * go} rz={(1 - clamp(drop)) * -10} light={0.85}
          above={<Touch x={bx} y={by} f={frame - tap} r={30} />}>
          <Draft plan={plan} seg={seg} frame={frame} t={t} spb={spb} />
          <Orb src={plan.film.dir + plan.film.faces.nova} x={bx} y={by} d={66} ring="supporter" t={t} glow={0.4} press={frame >= tap - 2 && frame <= tap + 4 ? 1 : 0} />
          <div style={{position: 'absolute', left: LW - PNW * clamp(k, 0, 1.02), top: 0, width: PNW, height: LH, background: APP.bg, overflow: 'hidden', boxShadow: '-16px 0 34px rgba(0,0,0,0.55)'}}>
            <Img src={file(plan, 'classic_bans.jpg')} style={{width: PNW}} />
          </div>
        </Device>
      </AbsoluteFill>
      {/* NEW */}
      <div style={{position: 'absolute', left: CX - 330, top: 790, transform: `translate(-50%,-50%) rotate(${-12 + 3 * Math.sin(t * 2)}deg) scale(${(stamp > 0 ? 2.2 - 1.2 * Math.min(1, stamp) : 0) * (1 - 0.6 * go)})`, opacity: clamp(stamp * 4) * (1 - go), zIndex: 30,
        padding: '18px 44px 24px', borderRadius: 30, background: `linear-gradient(180deg, #ffe37a, ${GOLD} 55%, #e59a00)`, boxShadow: `0 0 0 8px ${INK}, 0 0 0 14px rgba(255,255,255,0.3), 0 26px 60px rgba(0,0,0,0.6), 0 0 90px rgba(255,197,61,0.6)`,
        fontFamily: HEAD, fontSize: 104, color: '#fff', WebkitTextStroke: `11px ${INK}`, paintOrder: 'stroke fill', lineHeight: 1}}>NEW</div>
      <Sparks x={CX - 330} y={790} f={frame - slam - 8} n={26} color={GOLD} r={420} />
      <Flash f={frame - slam} a={0.6} />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

// ===================================================================== scenes
/** Three wins land as chips, then the bubble over the game catches fire and the camera dives at it. */
const Hook: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const ig = hit(seg, 4, spb), out = hit(seg, 5, spb);
  const clip = plan.film.clips.fire;
  const lit = clamp((frame - ig) / 5);
  const arrive = sp(frame + 6, 30, 0.5);
  const push = inOut((frame - ig + 1) / 18) * (1 - 0.55 * inOut((frame - out) / 16));
  const b = bubbleAt(plan);
  const y0 = 1180;
  const ox = CX + b.x, oy = y0 + b.y;
  const zoom = 1 + 1.25 * push;
  return (
    <AbsoluteFill>
      <Studio color={FIRE} t={t} cy={y0} power={0.12 + 0.88 * lit} floor={1560} />
      <AbsoluteFill style={{transform: `translate(${knock(frame - ig) * 10}px, ${knock(frame - ig - 1) * 16}px) scale(${zoom})`, transformOrigin: `${ox}px ${oy}px`}}>
        <Device w={LW} h={LH} y={y0} s={0.86 + 0.14 * arrive} rx={lerp(38, 8, clamp(arrive)) * (1 - push)} ry={lerp(-34, -6, clamp(arrive)) * (1 - push)} rz={-4 * (1 - push)} light={0.8}>
          <Clip plan={plan} name="fire" w={LW} from={Math.max(0, clip.at - ig / 30)} />
          <Match plan={plan} t={t} />
          <AbsoluteFill style={{background: `rgba(4,6,18,${0.45 * (1 - lit)})`}} />
        </Device>
        <Glow x={ox} y={oy} r={160 + 60 * Math.sin(t * 9)} color={FIRE} a={0.55 * lit} />
        <Drift x={ox} y={oy} t={t} on={lit} color="#ffb03a" spread={50} />
        <Shock x={ox} y={oy} f={frame - ig} color={FIRE} r={420} />
        <Sparks x={ox} y={oy} f={frame - ig} n={30} color="#ffb03a" r={360} />
      </AbsoluteFill>
      {[1, 2, 3].map((i) => {
        const h = hit(seg, i, spb);
        const gone = clamp((frame - ig - 6) / 10);
        return <Chip key={i} x={CX + (i - 2) * 250} y={600 - 40 * gone} k={(frame - h) / 16} text="WIN ✓" color={APP.win} lit={lit} />;
      }).map((c, i) => <div key={i} style={{opacity: 1 - clamp((frame - ig - 14) / 12)}}>{c}</div>)}
      <Flash f={frame - ig} a={0.7} len={9} color="#ffd7a8" />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** Two losses: the fire goes out and frost creeps over the glass. */
const Frost: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const hitAt = hit(seg, 1, spb);
  const clip = plan.film.clips.looks;
  const ice = clamp((frame - hitAt) / 8);
  const b = bubbleAt(plan);
  const y0 = 1180, ox = CX + b.x, oy = y0 + b.y;
  const push = 0.35 + 0.95 * inOut((frame - hitAt + 4) / 22);
  return (
    <AbsoluteFill>
      <Studio color={mix('#3D7BFF', ICE, ice)} t={t} cy={y0} power={0.5 + 0.5 * ice} floor={1560} />
      <AbsoluteFill style={{transform: `translate(${knock(frame - hitAt) * 8}px, ${knock(frame - hitAt - 1) * 12}px) scale(${1 + push})`, transformOrigin: `${ox}px ${oy}px`}}>
        <Device w={LW} h={LH} y={y0} rx={10} ry={12 - 8 * ice} rz={3} light={0.8}>
          <Clip plan={plan} name="looks" w={LW} from={Math.max(0, clip.marks.chill - hitAt / 30)} />
          <Match plan={plan} t={t} />
        </Device>
        <Glow x={ox} y={oy} r={170} color={ICE} a={0.5 * ice} />
        <Drift x={ox} y={oy - 160} t={t} on={ice} color="#e8fbff" up={false} spread={160} n={30} />
        <Shock x={ox} y={oy} f={frame - hitAt} color="#dff8ff" r={400} />
        <Sparks x={ox} y={oy} f={frame - hitAt} n={22} color="#bff1ff" r={330} />
      </AbsoluteFill>
      {/* frost on the camera's glass */}
      <AbsoluteFill style={{background: `radial-gradient(70% 55% at 50% 52%, rgba(0,0,0,0) 55%, ${alpha('#cdefff', 0.55 * ice)} 100%)`}} />
      <Flash f={frame - hitAt} a={0.55} color="#e9fbff" />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** Home's streak card lifts off the phone, grows into the card, and a tap shares it. */
const Share: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const a = hit(seg, 0, spb), b = hit(seg, 1, spb), c = hit(seg, 2, spb);
  const lift = sp(frame - a, 16, 0.7);
  const big = sp(frame - b, 18, 0.7);
  const arrive = sp(frame, 22, 0.55);
  const p = cut(plan, 'streak')!;
  const w = 960, h = (p.box[3] * w) / p.box[2];
  const cy = 860;
  return (
    <AbsoluteFill>
      <Studio color={FIRE} t={t} cy={1000} floor={1650} />
      <Device w={PW} h={PH} y={1180 + 90 * big} s={(0.92 + 0.08 * arrive) * (1 - 0.12 * big)} rx={lerp(28, 12, clamp(arrive))} ry={lerp(-26, -10, clamp(arrive))} rz={-3} light={0.7 - 0.4 * big}
        above={<Lift src={p.src} iw={p.iw} box={p.box} sw={PW} z={220} dy={-30} grow={0.06} k={lift * (1 - clamp(big * 1.4))} />}>
        <Still plan={plan} name="home" w={PW} />
        <AbsoluteFill style={{background: `rgba(3,5,16,${0.5 * big})`}} />
      </Device>
      {big > 0.01 && (
        <div style={{position: 'absolute', left: CX - w / 2, top: cy - h / 2 + 60 * knock(frame - c, 10), width: w, height: h, transform: `perspective(1400px) scale(${0.5 + 0.5 * big}) rotateX(${(1 - big) * 30 + 4 * Math.sin(t * 1.6)}deg) rotateY(${6 * Math.sin(t * 1.1)}deg)`, opacity: clamp(big * 3)}}>
          <Glow x={w / 2} y={h / 2} r={w * 0.62} color={FIRE} a={0.6} />
          <Piece {...p} w={w} r={34} rim="rgba(255,150,60,0.7)" />
          <Drift x={110} y={h / 2} t={t} on={1} color="#ffb03a" spread={40} n={18} />
          <Touch x={w * 0.876} y={h * 0.5} f={frame - c} r={44} />
          <Sparks x={w * 0.876} y={h * 0.5} f={frame - c - 2} n={20} color={GOLD} r={300} />
        </div>
      )}
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** The squad's week table: the friends on fire (and the one on ice) lift off the screen. */
const Squad: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const arrive = sp(frame, 22, 0.55);
  const rows: [string, string, number][] = [['row_mika', FIRE, -50], ['row_kiro', FIRE, 50], ['row_luna', ICE, -40]];
  return (
    <AbsoluteFill>
      <Studio color={FIRE} t={t} cy={1000} floor={1650} />
      <Device w={PW} h={PH} y={1170} s={0.92 + 0.08 * arrive} rx={lerp(24, 10, clamp(arrive))} ry={lerp(30, 12, clamp(arrive))} rz={2} light={0.6}
        above={<>{rows.map(([name, color, dx], i) => {
          const p = cut(plan, name);
          if (!p) return null;
          const k = sp(frame - hit(seg, i + 1, spb), 15, 0.7);
          const m = PW / p.iw, top = p.box[1] * m, hgt = p.box[3] * m;
          return (
            <React.Fragment key={name}>
              <div style={{position: 'absolute', left: -60, top: top - 30, width: PW + 120, height: hgt + 60, transform: `translateZ(${200 * k}px)`, background: `radial-gradient(50% 50% at 50% 50%, ${alpha(color, 0.55 * clamp(k))}, rgba(0,0,0,0))`}} />
              <Lift src={p.src} iw={p.iw} box={p.box} sw={PW} z={230} dx={dx} grow={0.12} k={k} />
            </React.Fragment>
          );
        })}</>}>
        <Still plan={plan} name="squad" w={PW} />
      </Device>
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** A friend's card: the tap, the card, a cheer flying up. */
const Friend: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const tap = hit(seg, 0, spb), cheer = hit(seg, 2, spb);
  const arrive = sp(frame, 22, 0.55);
  const clip = plan.film.clips?.friend;
  const m = PW / 1080;
  return (
    <AbsoluteFill>
      <Studio color="#FF5C8A" t={t} cy={1000} floor={1650} />
      <Device w={PW} h={PH} y={1170} s={0.92 + 0.08 * arrive} rx={lerp(26, 8, clamp(arrive))} ry={lerp(-28, -8, clamp(arrive))} rz={-2} light={0.6}
        above={<>
          {clip && <Touch x={clip.tapAt[0] * m} y={clip.tapAt[1] * m} f={frame - tap} r={30} />}
          {clip && <Touch x={clip.cheerAt[0] * m} y={clip.cheerAt[1] * m} f={frame - cheer} r={30} />}
        </>}>
        {clip ? <Clip plan={plan} name="friend" w={PW} from={Math.max(0, clip.marks.tap - tap / 30)} /> : <Still plan={plan} name="card" w={PW} />}
      </Device>
      {[...Array(12).keys()].map((i) => {
        const f = frame - cheer - i * 2.2;
        if (f < 0 || f > 40) return null;
        const u = f / 40, x = CX + 120 + (random(`fx${i}`) - 0.3) * 420 + 60 * Math.sin(f * 0.2 + i), y = 1300 - 900 * outCubic(u);
        return <div key={i} style={{position: 'absolute', left: x, top: y, fontSize: 70 + 50 * random(`fs${i}`), transform: `translate(-50%,-50%) rotate(${(random(`fr${i}`) - 0.5) * 50}deg) scale(${sp(f, 8, 0.6)})`, opacity: 1 - clamp((u - 0.7) / 0.3)}}>{['🔥', '👑', '😮', '🔥'][i % 4]}</div>;
      })}
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** The feed: the squad's games, scrolling by, cheers rising beside them. */
const Feed: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const pop = hit(seg, 1, spb);
  const arrive = sp(frame, 22, 0.55);
  const has = !!plan.film.clips?.feed;
  return (
    <AbsoluteFill>
      <Studio color="#8B6BFF" t={t} cy={1000} floor={1650} />
      <Device w={PW} h={PH} y={1170} s={0.92 + 0.08 * arrive} rx={lerp(30, 6, clamp(arrive)) + 3 * Math.sin(t)} ry={lerp(26, 10, clamp(arrive)) + 4 * Math.sin(t * 0.8)} rz={2} light={0.6}>
        {has ? <Clip plan={plan} name="feed" w={PW} /> : <Still plan={plan} name="feed" w={PW} />}
      </Device>
      {['🔥', '😂', '👑', '👏', '🔥'].map((e, i) => {
        const f = frame - pop - i * 4;
        const k = sp(f, 12, 0.6);
        return <div key={i} style={{position: 'absolute', left: CX + (i % 2 ? 340 : -340) + 20 * Math.sin(t * 2 + i), top: 760 + i * 170 - 14 * Math.sin(t * 2.4 + i), fontSize: 92, transform: `translate(-50%,-50%) scale(${k})`, opacity: clamp(k * 2)}}>{e}</div>;
      })}
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** A race: you against a friend, first to five Ranked wins. */
const Race: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const a = hit(seg, 0, spb), b = hit(seg, 1, spb), c = hit(seg, 2, spb);
  const k = sp(frame - a, 16, 0.6);
  const lift = sp(frame - b, 15, 0.7);
  const p = cut(plan, 'challenges');
  const pip = (side: number, i: number) => {
    // you fill five, the friend three; your fifth lands on the ding
    const at = side < 0 ? lerp(a + 6, c, i / 4) : a + 10 + i * 9;
    if (side > 0 && i > 2) return 0;
    return sp(frame - at, 10, 0.6);
  };
  const win = sp(frame - c, 14, 0.6);
  const y = 800;
  return (
    <AbsoluteFill>
      <Studio color="#FF4F64" t={t} cy={y + 300} floor={1700} />
      <Device w={PW} h={PH} y={1610} s={0.9} rx={22} ry={-12} light={0.5}
        above={p ? <Lift src={p.src} iw={p.iw} box={p.box} sw={PW} z={240} grow={0.1} dy={-20} k={lift} /> : null}>
        <Still plan={plan} name="squad" w={PW} />
      </Device>
      <div style={{position: 'absolute', left: 0, top: 0, width: W, height: 1100, transform: `scale(${0.6 + 0.4 * k}) translateY(${knock(frame - a) * 10}px)`, transformOrigin: `${CX}px ${y}px`, opacity: clamp(k * 3)}}>
        {[-1, 1].map((side) => (
          <div key={side} style={{position: 'absolute', left: CX + side * 300 - 105, top: y - 175, width: 210, height: 210, borderRadius: '50%', overflow: 'hidden', boxShadow: `0 0 0 8px ${INK}, 0 0 0 16px ${side < 0 ? GOLD : '#9fb3ff'}, 0 24px 50px rgba(0,0,0,0.6)`,
            transform: `scale(${side < 0 ? 1 + 0.12 * win : 1 - 0.1 * win})`}}>
            <Img src={face(plan, side < 0 ? 'nova' : 'kiro')} style={{width: 210, height: 210}} />
          </div>
        ))}
        <div style={{position: 'absolute', left: 0, width: W, top: y - 120, textAlign: 'center', fontFamily: HEAD, fontSize: 120, color: '#fff', WebkitTextStroke: `12px ${INK}`, paintOrder: 'stroke fill'}}>VS</div>
        {[-1, 1].map((side) => (
          <div key={side} style={{position: 'absolute', left: CX + side * 300 - 140, top: y + 70, width: 280, display: 'flex', justifyContent: 'center', gap: 12}}>
            {[0, 1, 2, 3, 4].map((i) => {
              const q = pip(side, i);
              return <div key={i} style={{width: 42, height: 42, borderRadius: 12, background: q > 0.05 ? (side < 0 ? APP.win : '#9fb3ff') : 'rgba(255,255,255,0.12)', transform: `scale(${0.7 + 0.3 * Math.min(1.2, q)})`, boxShadow: `0 0 0 4px ${INK}`}} />;
            })}
          </div>
        ))}
        <Pill text="FIRST TO 5 RANKED WINS · 24 H" y={y + 190} k={k} size={34} />
        {win > 0.01 && <div style={{position: 'absolute', left: CX - 300 + 40, top: y - 250, fontSize: 96, transform: `scale(${win}) rotate(${-12 + 6 * Math.sin(t * 3)}deg)`}}>👑</div>}
        <Sparks x={CX - 300} y={y - 70} f={frame - c} n={26} color={GOLD} r={420} />
      </div>
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** The coach names your nemesis; then the day's puzzle. */
const Home: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const a = hit(seg, 1, spb), b = hit(seg, 2, spb);
  const one = sp(frame - a, 15, 0.7) * (1 - sp(frame - b + 6, 10, 0.8));
  const two = sp(frame - b, 15, 0.7);
  const swap = inOut((frame - b + 6) / 12);
  const arrive = sp(frame, 22, 0.55);
  const nem = cut(plan, 'nemesis'), puz = cut(plan, 'puzzle');
  return (
    <AbsoluteFill>
      <Studio color={mix('#FF4F64', '#35D07F', swap)} t={t} cy={1000} floor={1650} />
      <Device w={PW} h={PH} y={1170} s={0.92 + 0.08 * arrive} rx={lerp(26, 10, clamp(arrive))} ry={lerp(-24, -10, clamp(arrive)) + 18 * swap} light={0.6}
        above={<>
          {nem && swap < 0.5 && <Lift src={nem.src} iw={nem.iw} box={nem.box} sw={PW} z={260} grow={0.16} k={one} />}
          {puz && swap >= 0.5 && <Lift src={puz.src} iw={puz.iw} box={puz.box} sw={PW} z={240} grow={0.12} dy={-20} k={two} />}
        </>}>
        <div style={{position: 'absolute', inset: 0, opacity: 1 - swap}}><Still plan={plan} name="home1" w={PW} /></div>
        <div style={{position: 'absolute', inset: 0, opacity: swap, transform: `translateY(${80 * (1 - swap)}px)`}}><Still plan={plan} name="home2" w={PW} /></div>
      </Device>
      <Glow x={CX} y={1170 + (swap < 0.5 ? -340 : 300)} r={420} color={swap < 0.5 ? '#FF4F64' : '#35D07F'} a={0.35 * (swap < 0.5 ? one : two)} />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** The daily gift: seven days light up, and the seventh is a ring. */
const Gift: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const a = hit(seg, 0, spb), ring = hit(seg, 8, spb);
  const k = sp(frame - a, 16, 0.6);
  const reveal = sp(frame - ring, 20, 0.55);
  const g = cut(plan, 'gift');
  const y = 760;
  return (
    <AbsoluteFill>
      <Studio color={mix(GOLD, '#FF8AC8', reveal)} t={t} cy={y + 250} floor={1700} />
      {/* the card: the app's own if it was filmed, else drawn like it */}
      <div style={{position: 'absolute', left: CX - 470, top: 1330, width: 940, transform: `perspective(1400px) rotateX(${(1 - k) * 40 + 6}deg) scale(${0.7 + 0.3 * k})`, opacity: clamp(k * 3) * (1 - 0.6 * reveal)}}>
        {g ? <Piece {...g} w={940} r={30} rim="rgba(255,197,61,0.6)" /> : (
          <div style={{height: 220, borderRadius: 30, background: `linear-gradient(180deg, ${APP.surface2}, ${APP.surface})`, boxShadow: `0 0 0 3px ${INK}, 0 0 0 5px rgba(255,197,61,0.6), 0 30px 60px rgba(0,0,0,0.6)`, display: 'flex', alignItems: 'center', gap: 30, padding: '0 40px'}}>
            <div style={{fontSize: 110}}>🎁</div>
            <div>
              <div style={{fontFamily: BODY, fontSize: 34, color: GOLD, letterSpacing: 3}}>DAILY GIFT 1/3</div>
              <div style={{fontFamily: BODY, fontSize: 54, color: '#fff'}}>+100 Pass XP</div>
            </div>
          </div>
        )}
      </div>
      {/* the week: day one already lit, days two to seven on the beat */}
      {[0, 1, 2, 3, 4, 5, 6].map((i) => {
        const on = i === 0 ? k : sp(frame - hit(seg, i + 1, spb), 10, 0.6);
        const x = CX + (i - 3) * 138, last = i === 6;
        return (
          <div key={i} style={{position: 'absolute', left: x - 56, top: 1130 - 56, width: 112, height: 112, borderRadius: '50%', opacity: clamp(k * 3),
            background: on > 0.05 ? (last ? `conic-gradient(from ${t * 120}deg, ${RINGS.sunrise.join(',')})` : `linear-gradient(180deg, #ffe37a, ${GOLD})`) : 'rgba(255,255,255,0.08)',
            boxShadow: `0 0 0 6px ${INK}, 0 0 ${40 * on}px ${alpha(GOLD, 0.7 * on)}`, transform: `scale(${0.8 + 0.2 * Math.min(1.25, on)})`, display: 'flex', alignItems: 'center', justifyContent: 'center',
            fontFamily: HEAD, fontSize: 50, color: on > 0.05 ? INK : 'rgba(255,255,255,0.5)'}}>{last ? '★' : i + 1}</div>
        );
      })}
      {/* day seven: the Sunrise ring, on your bubble */}
      {reveal > 0.01 && (
        <>
          {[...Array(16).keys()].map((n) => (
            <div key={n} style={{position: 'absolute', left: CX - 14, top: y - 1000, width: 28, height: 1000, transformOrigin: '50% 100%', transform: `rotate(${n * 22.5 + t * 16}deg)`, opacity: clamp(reveal) * 0.5,
              background: 'linear-gradient(0deg, rgba(255,170,120,0.6), rgba(255,170,120,0))', clipPath: 'polygon(42% 100%, 58% 100%, 100% 0, 0 0)'}} />
          ))}
          <Orb src={plan.film.dir + plan.film.faces.nova} x={CX} y={y} d={330 * reveal} ring="sunrise" t={t * 1.4} glow={0.6} />
          <Pill text="SUNRISE RING" y={y + 270} k={reveal} size={40} color={GOLD} />
        </>
      )}
      <Shock x={CX} y={y} f={frame - ring} color="#ffc6a8" r={800} />
      <Sparks x={CX} y={y} f={frame - ring - 2} n={34} color="#ffb98a" r={640} len={28} />
      <Flash f={frame - ring} a={0.6} color="#fff0e0" />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** Rings on the bubble over the game, one per beat. */
const Rings: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const {fps} = useVideoConfig();
  const names = ['sunrise', 'prism', 'galaxy', 'supporter'];
  const at = names.map((_, i) => hit(seg, i, spb));
  const out = hit(seg, 3, spb) + 20;
  let n = 0;
  at.forEach((h, i) => { if (frame >= h - 3) n = i; });
  const since = frame - at[n];
  const b = bubbleAt(plan);
  const y0 = 1160, ox = CX + b.x, oy = y0 + b.y;
  const zoom = 1 + 1.9 * inOut(frame / 16) * (1 - inOut((frame - out) / 14));
  const whip = since < 8 && n > 0 ? (1 - since / 8) : 0;
  const color = RINGS[names[n]][1];
  return (
    <AbsoluteFill>
      <Studio color={color} t={t} cy={y0} floor={1560} />
      <AbsoluteFill style={{transform: `scale(${zoom}) translateX(${whip * -120}px)`, transformOrigin: `${ox}px ${oy}px`}}>
        <Device w={LW} h={LH} y={y0} rx={8} ry={-10} rz={-2} light={0.7}>
          {names.map((name, i) => (
            <Sequence key={name} from={Math.round((i ? at[i] - 3 : -30) * fps / 30)} durationInFrames={i < names.length - 1 ? Math.round((at[i + 1] - (i ? at[i] - 3 : -30)) * fps / 30) : undefined} layout="none">
              <Clip plan={plan} name={`ring_${name}`} w={LW} />
            </Sequence>
          ))}
        </Device>
        <Glow x={ox} y={oy} r={150} color={color} a={0.45} />
        <Shock x={ox} y={oy} f={since} color={color} r={260} len={14} />
      </AbsoluteFill>
      <Pill text={`${names[n].toUpperCase()} RING`} y={1640} k={sp(since, 10, 0.6)} size={40} />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** What it always did, fast: picks, bans and counters, from the bubble's panel. */
const Classic: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const cards = plan.film.classic as {src: string; iw: number; box: number[]}[];
  const enter = hit(seg, 0, spb);
  const fan = inOut((frame - hit(seg, 3, spb) - 16) / 16);
  // the card on top is the one last named
  const named = cards.map((_, i) => hit(seg, i + 1, spb) - 4);
  let top = -1;
  named.forEach((h, i) => { if (frame >= h) top = i; });
  return (
    <AbsoluteFill>
      <Studio color="#3D7BFF" t={t} cy={1050} floor={1700} />
      {cards.map((c, i) => {
        const k = sp(frame - enter - i * 4, 18, 0.6);
        const pop = sp(frame - named[i], 10, 0.5);
        const w = 900, h = (c.box[3] * w) / c.box[2];
        const stack = 1080 - (i === top ? 40 : 0) + (cards.length - 1 - i) * 26;
        const y = lerp(stack + (1 - clamp(k)) * 900, 760 + i * 330, fan);
        const z = fan > 0.5 ? i : i === top ? 9 : i;
        return (
          <div key={i} style={{position: 'absolute', left: CX - w / 2, top: y - h / 2, width: w, height: h, zIndex: z,
            transform: `perspective(1500px) rotateX(${(1 - clamp(k)) * 50}deg) rotateZ(${lerp((i - 1) * 5 * (1 - (i === top ? 1 : 0)), 0, fan)}deg) scale(${lerp((i === top ? 1.02 : 0.9) + 0.06 * Math.sin(Math.PI * clamp(pop)), 0.92, fan)})`,
            opacity: clamp(k * 3)}}>
            <Piece src={file(plan, c.src)} iw={c.iw} box={c.box} w={w} r={28} rim={i === top && fan < 0.5 ? 'rgba(255,197,61,0.8)' : undefined} />
          </div>
        );
      })}
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

/** The name, and where to get it. */
const Outro: React.FC<P> = ({plan, seg, frame, t, spb}) => {
  const a = hit(seg, 0, spb), b = hit(seg, 1, spb), c = hit(seg, 2, spb);
  const k = sp(frame - a, 18);
  const faces: string[] = [...Object.values(plan.film.faces as Record<string, string>).map((f) => plan.film.dir + f), ...plan.top.map((x: any) => x.face)];
  const y = 900;
  return (
    <AbsoluteFill>
      <Studio color={FIRE} t={t} cy={y} floor={1620} />
      {[...Array(18).keys()].map((n) => (
        <div key={n} style={{position: 'absolute', left: CX - 16, top: y - 1200, width: 32, height: 1200, transformOrigin: '50% 100%', transform: `rotate(${n * 20 + t * 14}deg)`, opacity: clamp(k) * 0.5, background: 'linear-gradient(0deg, rgba(255,150,60,0.55), rgba(255,150,60,0))', clipPath: 'polygon(44% 100%, 56% 100%, 100% 0, 0 0)'}} />
      ))}
      <Glow x={CX} y={y} r={720} color={FIRE} a={0.45} />
      {faces.map((src, i) => {
        const ang = (i / faces.length) * Math.PI * 2 + t * 0.7;
        const r = 430 * sp(frame - a - 2, 22, 0.6), depth = (Math.sin(ang) + 1) / 2, size = 100 + 56 * depth;
        return <Img key={i} src={staticFile(src)} style={{position: 'absolute', left: CX + Math.cos(ang) * r - size / 2, top: y + Math.sin(ang) * r * 0.4 - size / 2, width: size, height: size, borderRadius: size * 0.26, zIndex: depth > 0.5 ? 6 : 1, opacity: 0.45 + 0.55 * depth, boxShadow: `0 0 0 4px ${INK}, 0 20px 40px rgba(0,0,0,0.5)`}} />;
      })}
      <div style={{position: 'absolute', left: CX - 170, top: y - 170, width: 340, height: 340, zIndex: 4, transform: `perspective(1200px) rotateY(${(1 - clamp(k)) * 200 + 10 * Math.sin(t * 1.4)}deg) rotateX(${5 * Math.sin(t)}deg) scale(${0.2 + 0.8 * k})`}}>
        <Img src={staticFile('app-icon.png')} style={{width: 340, height: 340, borderRadius: 88, boxShadow: `0 0 0 8px ${INK}, 0 0 0 16px rgba(255,255,255,0.2), 0 60px 110px rgba(0,0,0,0.65)`}} />
        <div style={{position: 'absolute', inset: 0, borderRadius: 88, overflow: 'hidden'}}><div style={{position: 'absolute', inset: 0, background: 'linear-gradient(115deg, rgba(255,255,255,0) 40%, rgba(255,255,255,0.55) 50%, rgba(255,255,255,0) 60%)', transform: `translateX(${-140 + 290 * clamp((frame - a - 14) / 26)}%)`}} /></div>
      </div>
      <Shock x={CX} y={y} f={frame - a} color={FIRE} r={900} />
      <Sparks x={CX} y={y} f={frame - a - 2} n={34} r={720} len={28} color="#ffb03a" />
      <div style={{position: 'absolute', left: 0, width: W, top: 1150, textAlign: 'center', fontFamily: HEAD, fontSize: 118, lineHeight: 1, color: '#fff', WebkitTextStroke: `12px ${INK}`, paintOrder: 'stroke fill', textShadow: '0 8px 0 #1b2350, 0 24px 50px rgba(0,0,0,0.6)', opacity: clamp(sp(frame - b, 12) * 2), transform: `translateY(${46 * (1 - clamp(sp(frame - b, 14)))}px)`}}>BrawlZone Bubble</div>
      <div style={{position: 'absolute', left: CX, top: 1392, transform: `translate(-50%,-50%) scale(${sp(frame - c, 13) * (1 + 0.025 * Math.sin(t * 6))})`, display: 'flex', alignItems: 'center', gap: 24, padding: '28px 56px 32px', borderRadius: 999, background: 'linear-gradient(180deg, #ffffff, #dfe6fb)', boxShadow: `0 0 0 7px ${INK}, 0 0 0 11px rgba(255,255,255,0.25), 0 26px 60px rgba(0,0,0,0.55)`}}>
        <svg width={70} height={76} viewBox="0 0 64 70"><path d="M4 4 L36 35 L4 66 Z" fill="#00c3ff" /><path d="M4 4 L47 26 L36 35 Z" fill="#00e676" /><path d="M4 66 L47 44 L36 35 Z" fill="#ff3d4f" /><path d="M36 35 L47 26 L62 35 L47 44 Z" fill="#ffc400" /></svg>
        <span style={{fontFamily: BODY, fontSize: 70, color: '#12162e', whiteSpace: 'nowrap'}}>Free on Google Play</span>
      </div>
      <Flash f={frame - a} a={0.7} />
      <Say seg={seg} frame={frame} />
    </AbsoluteFill>
  );
};

const SCENES: Record<string, React.FC<P>> = {
  n_intro: Intro, n_hook: Hook, n_frost: Frost, n_share: Share, n_squad: Squad, n_friend: Friend, n_feed: Feed, n_race: Race, n_home: Home,
  n_gift: Gift, n_rings: Rings, n_classic: Classic, n_outro: Outro,
};
const CUTS: Record<string, string> = {
  n_hook: 'zoom', n_frost: 'left', n_share: 'zoom', n_squad: 'cube', n_friend: 'zoom', n_feed: 'left', n_race: 'cube', n_home: 'up',
  n_gift: 'zoom', n_rings: 'left', n_classic: 'cube', n_outro: 'zoom',
};
const CUT = 11;

export const AppNew: React.FC<{plan: Plan}> = ({plan}) => {
  const spb = plan.step * 30, real = plan.step * plan.fps, over = Math.ceil((CUT * plan.fps) / 30);
  const n = plan.segments.length;
  return (
    <AbsoluteFill style={{background: '#04050d'}}>
      {plan.segments.map((seg, i) => {
        const from = Math.round(seg.start * real);
        const dur = Math.round((seg.start + seg.len) * real) - from;
        const Scene = SCENES[seg.kind];
        if (!Scene) return null;
        return (
          <Sequence key={i} from={from} durationInFrames={dur + (i < n - 1 ? over : 0)}>
            <Shot seg={seg} plan={plan} spb={spb} dur={(dur * 30) / plan.fps} Scene={Scene} into={i > 0 ? CUTS[seg.kind] : undefined} next={i < n - 1 ? CUTS[plan.segments[i + 1].kind] : undefined} />
          </Sequence>
        );
      })}
    </AbsoluteFill>
  );
};
