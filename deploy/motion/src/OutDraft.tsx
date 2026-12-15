// "Can you outdraft this app?" (2026-12-15): three real drafts, the viewer
// picks against the clock, then the Bubble app opens and answers. The boards
// copy the game's own draft screen; the panels are photographs of the Draft
// tab holding exactly these drafts, so every number is the app's.
// Times are in thirtieths of a second at any frame rate, as in FilmKit.
import React from 'react';
import {AbsoluteFill, Img, random, staticFile, useCurrentFrame} from 'remotion';
import {Backdrop, Burst, Chip, Confetti, Flare, Halo, Label, Logo, SpeedLines, Star, Swipe, Title} from './fx';
import {APP, Device, Flash, Orb, Shock, Sparks, Touch, inOut, lerp, sp} from './FilmKit';
import {BODY, DEEP, H, HEAD, INK, W, alpha, clamp, mix, outBack, outCubic, shade} from './theme';

type S = {seg: any; plan: any; f: number; b: number; t: number; spb: number};
const a = (n: string) => staticFile(`a/${n}`);
const GREEN = '#35d07f', RED = '#ff3d55', CALM = '#ffd23f';
/** 0 before `at`, pops to 1 over `len` thirtieths. */
const pop = (f: number, at: number, len = 10, over = 1.8) => (f <= at ? 0 : outBack((f - at) / len, over));
const beatPulse = (b: number) => Math.max(0, 1 - (b % 1) * 2.6);

// ---------------------------------------------------------- the app's panel
const Btn: React.FC<{bg: string; d: string; stroke?: boolean; k: number}> = ({bg, d, stroke, k}) => (
  <div style={{width: 32 * k, height: 32 * k, marginLeft: 6 * k, borderRadius: 10 * k, border: `${2 * k}px solid #050A1F`, background: bg, display: 'flex', alignItems: 'center', justifyContent: 'center', boxSizing: 'border-box'}}>
    <svg viewBox="0 0 24 24" width={18 * k} height={18 * k}><path d={d} fill={stroke ? 'none' : '#fff'} stroke={stroke ? '#fff' : 'none'} strokeWidth={3.2} strokeLinecap="round" /></svg>
  </div>
);
const AppPanel: React.FC<{w: number; h: number; line: string; children: React.ReactNode}> = ({w, h, line, children}) => {
  const k = w / 460;
  return (
    <div style={{position: 'absolute', left: 0, top: 0, width: w, height: h, borderRadius: 22 * k, overflow: 'hidden', background: APP.bg, boxShadow: `0 0 0 5px #e6a72f, 0 0 0 11px ${INK}, 0 34px 90px rgba(0,0,0,0.8)`}}>
      <div style={{position: 'absolute', left: 0, right: 0, top: 0, height: 48 * k, background: `radial-gradient(${552 * k}px ${228 * k}px at 50% 0, #2A3F9E 0%, #162257 48%, #0A1233 100%)`}}>
        <div style={{position: 'absolute', left: w / 2 - 18 * k, top: 4 * k, width: 36 * k, height: 4 * k, borderRadius: 9, background: 'rgba(255,255,255,0.4)'}} />
        <div style={{display: 'flex', alignItems: 'center', height: '100%', boxSizing: 'border-box', padding: `${10 * k}px ${8 * k}px ${4 * k}px ${12 * k}px`}}>
          <div style={{width: 30 * k, height: 30 * k, borderRadius: '50%', overflow: 'hidden', boxShadow: `0 0 0 ${1.7 * k}px #ffc53d`}}><Img src={a('face.png')} style={{width: 43 * k, margin: -6.5 * k, maxWidth: 'none'}} /></div>
          <div style={{flex: 1, paddingLeft: 9 * k}}>
            <div style={{fontFamily: BODY, fontSize: 15 * k, lineHeight: 1.05, color: '#f4f7ff'}}>Bot</div>
            <div style={{fontFamily: 'Arial, sans-serif', fontSize: 11 * k, lineHeight: 1.2, marginTop: 2 * k, color: '#ffc53d'}}>{line}</div>
          </div>
          <Btn k={k} bg="linear-gradient(#C9A8FF,#7A4CFF)" stroke d="M4.2,10.6a6.4,6.4 0 1,0 12.8,0a6.4,6.4 0 1,0 -12.8,0M15.6,15.6L20.4,20.4" />
          <Btn k={k} bg="linear-gradient(#2C3E86,#1A2759)" d="M9.9,5a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0M9.9,12a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0M9.9,19a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0" />
          <Btn k={k} bg="linear-gradient(#2C3E86,#1A2759)" d="M6.4,5L12,10.6L17.6,5L19,6.4L13.4,12L19,17.6L17.6,19L12,13.4L6.4,19L5,17.6L10.6,12L5,6.4Z" />
        </div>
      </div>
      <div style={{position: 'absolute', left: 0, top: 48 * k, width: w, height: h - 48 * k, overflow: 'hidden'}}>{children}</div>
    </div>
  );
};

// ------------------------------------------------------- the game's draft look
const Clock: React.FC<{size: number}> = ({size}) => (
  <svg width={size} height={size} viewBox="0 0 40 40"><circle cx="20" cy="20" r="16" fill="#fff" stroke="#ffb21e" strokeWidth="6" /><path d="M20 11 V21 H27" fill="none" stroke={INK} strokeWidth="4" strokeLinecap="round" /></svg>
);
const TimeBar: React.FC<{y: number; n: number | null; left: number; hot: number; hit: number}> = ({y, n, left, hot, hit}) => (
  <div style={{position: 'absolute', left: 30, top: y, width: 1020, height: 112}}>
    <div style={{position: 'absolute', inset: 0, transform: 'skewX(-7deg)', borderRadius: 10, overflow: 'hidden', background: hot > 0 ? `linear-gradient(180deg, ${mix('#14151c', '#e3122c', hot)}, ${mix('#000000', '#8d0012', hot)})` : 'linear-gradient(180deg,#14151c,#000)', boxShadow: `0 0 0 6px ${INK}, 0 12px 0 6px ${DEEP}`}}>
      <div style={{position: 'absolute', left: 0, bottom: 0, height: 13, width: `${clamp(left) * 100}%`, background: hot > 0.5 ? '#fff' : CALM}} />
    </div>
    <div style={{position: 'absolute', left: 48, top: 44, transform: 'translateY(-50%)', marginTop: 6}}><Label text="TIME TO PICK" size={66} /></div>
    <div style={{position: 'absolute', right: 50, top: 50, transform: `translateY(-50%) scale(${1 + 0.35 * hit})`, transformOrigin: '80% 50%', display: 'flex', alignItems: 'center', gap: 14}}>
      <Clock size={62} /><Label text={n === null ? '...' : `${n}s`} size={78} color={hot > 0.5 ? '#fff' : CALM} />
    </div>
  </div>
);
const Tile: React.FC<{face?: string; side: 'blue' | 'red'; k: number; size: number; hot?: boolean; b: number; spin?: string}> = ({face, side, k, size, hot, b, spin}) => (
  <div style={{position: 'relative', width: size, height: size, transform: `scale(${hot ? 1 + 0.035 * beatPulse(b) : 1})`}}>
    <div style={{position: 'absolute', inset: 0, borderRadius: 22, background: side === 'blue' ? '#0a1fa8' : '#6d0008', boxShadow: `inset 0 0 0 5px rgba(0,0,0,0.35)`}} />
    {face && k > 0 && (
      <div style={{position: 'absolute', inset: 0, borderRadius: 22, overflow: 'hidden', opacity: clamp(k * 3), transform: `scale(${1 + 1.5 * (1 - clamp(k)) + 0.1 * Math.max(0, k - 1)}) rotate(${(1 - clamp(k)) * -14}deg)`, boxShadow: `0 0 0 7px ${INK}, 0 12px 0 7px ${DEEP}`}}>
        <Img src={a(`f_${face}.webp`)} style={{width: '100%', height: '100%'}} />
        <div style={{position: 'absolute', inset: 0, background: 'linear-gradient(150deg, rgba(255,255,255,0.28), rgba(255,255,255,0) 40%)'}} />
      </div>
    )}
    {hot && (
      <>
        <div style={{position: 'absolute', inset: 0, borderRadius: 22, background: `linear-gradient(180deg, #3f7bff, #1a3df0)`, boxShadow: `0 0 0 9px #fff, 0 0 ${30 + 40 * beatPulse(b)}px 12px rgba(255,255,255,0.6)`, overflow: 'hidden'}}>
          {spin && <Img src={a(`f_${spin}.webp`)} style={{width: '100%', height: '100%', opacity: 0.35}} />}
        </div>
        <div style={{position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', paddingTop: 10}}><Label text="?" size={size * 0.74} color={CALM} /></div>
      </>
    )}
  </div>
);
const Block: React.FC<{y: number; h: number; side: 'blue' | 'red'; x: number; children: React.ReactNode; tag: string}> = ({y, h, side, x, children, tag}) => (
  <div style={{position: 'absolute', left: 30 + x, top: y, width: 1020, height: h}}>
    <div style={{position: 'absolute', inset: 0, transform: 'skewX(-4deg)', borderRadius: 12, overflow: 'hidden', background: side === 'blue' ? 'linear-gradient(180deg,#2c5cff,#0f2bd8)' : 'linear-gradient(180deg,#d3101f,#8c000c)', boxShadow: `0 0 0 6px ${INK}, 0 12px 0 6px ${DEEP}`}}>
      <div style={{position: 'absolute', left: 0, top: 0, bottom: 0, width: 74, background: side === 'blue' ? '#0a1c9c' : '#560006'}} />
      <div style={{position: 'absolute', inset: 0, backgroundImage: 'repeating-linear-gradient(118deg, rgba(255,255,255,0.07) 0 40px, transparent 40px 120px)'}} />
    </div>
    <div style={{position: 'absolute', left: 37, top: h / 2, transform: 'translate(-50%,-50%) rotate(-90deg)'}}><Label text={tag} size={40} color={side === 'blue' ? '#bcd0ff' : '#ffc2c2'} /></div>
    <div style={{position: 'absolute', left: 96, right: 22, top: 0, bottom: 0, display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>{children}</div>
  </div>
);

// ---------------------------------------------------------------- the hook
const G0 = 739;
const CYCLE = ['edgar', 'piper', 'shelly', 'spike', 'nori', 'mortis', 'rico', 'lou', 'amber', 'bibi', 'colette', 'brock'];
const Hook: React.FC<S> = ({f, b, t, seg, spb}) => {
  const z = 1080 / 590, top = 606, n = Math.min(812, G0 + Math.floor(f));
  const pulse = 1 + 0.03 * beatPulse(b);
  const cyc = CYCLE[Math.floor(f / 3.04) % CYCLE.length], bump = 1 - ((f / 3.04) % 1);
  const late = clamp((f - 2.4 * spb) / 20);
  return (
    <AbsoluteFill>
      <Backdrop color="#3c46ff" t={t + 1} rays={0.9} cy={330} />
      <div style={{position: 'absolute', left: 0, top, width: W, height: H - top, overflow: 'hidden', boxShadow: `0 -10px 0 ${INK}`}}>
        <Img src={staticFile(`g/0${n}.webp`)} style={{position: 'absolute', left: 0, top: 0, width: 1616 * z, height: 720 * z, maxWidth: 'none'}} />
        {/* faces racing through the empty slot */}
        <div style={{position: 'absolute', left: 0, top: 222 * z, width: 572 * z, height: 124 * z, overflow: 'hidden'}}>
          <div style={{position: 'absolute', left: 250, top: 10, width: 208, height: 208, borderRadius: 20, overflow: 'hidden', transform: `translateY(${-26 * bump}px)`, boxShadow: `0 0 0 7px ${INK}`}}><Img src={a(`f_${cyc}.webp`)} style={{width: '100%', height: '100%'}} /></div>
          <div style={{position: 'absolute', left: 500, top: 114, transform: `translateY(-50%) scale(${1 + 0.1 * beatPulse(b)})`, transformOrigin: '0 50%'}}><Label text="WHO?" size={120} color={CALM} /></div>
        </div>
        <div style={{position: 'absolute', inset: 0, boxShadow: `inset 0 0 ${90 + 60 * beatPulse(b)}px ${20 * late + 20 * late * beatPulse(b)}px rgba(255,0,30,${0.75 * late})`}} />
      </div>
      <Title text="CAN YOU" size={118} frame={f + 30} y={140} pop={pulse} />
      <Title text="OUTDRAFT" size={212} gold frame={f + 30} y={288} pop={pulse} glow="#1a1a6e" />
      <Title text="THIS APP?" size={150} frame={f + 30} x={452} y={464} pop={pulse} maxWidth={760} />
      <div style={{position: 'absolute', left: 920, top: 462, transform: `translate(-50%,-50%) rotate(${8 * Math.sin(t * 5)}deg) scale(${pulse})`, borderRadius: 48, boxShadow: `0 0 0 7px ${INK}, 0 14px 0 7px ${DEEP}`}}><Logo size={178} /></div>
      <Chip text="3 DRAFTS. YOU VS THE APP." color={RED} size={58} x={W / 2} y={1690} scale={pop(f, 0.9 * spb, 9)} rot={-3} />
      <SpeedLines t={t} a={0.35 * late} cy={1200} />
    </AbsoluteFill>
  );
};

// --------------------------------------------------------------- one round
const COUNT_AT = 4, TICK = 2, N = 5;           // the clock: five numbers, two beats each
const TAP = COUNT_AT + TICK * N;               // the bubble
const PICK = TAP + 2.2, SHOW = TAP + 4.4;      // the #1 pick tapped, the answer
const PW = 1000, PK = PW / 460, PX = 40, PY = 96, PH = 48 * PK + PW * 1290 / 1380 - 4;
const BX = 968, BY = 700;

const Header: React.FC<{r: any; f: number; y?: number}> = ({r, f, y = 176}) => (
  <div style={{position: 'absolute', left: W / 2, top: y, transform: `translate(-50%,-50%) scale(${pop(f, -4, 9)})`, display: 'flex', alignItems: 'center', gap: 16, padding: '8px 34px 12px 14px', borderRadius: 999, whiteSpace: 'nowrap', background: 'rgba(6,8,24,0.88)', boxShadow: `0 0 0 5px ${r.color}, 0 0 0 11px ${INK}`}}>
    <Img src={a(`${r.rank}.png`)} style={{width: 88, height: 88, objectFit: 'contain'}} />
    <Label text={r.word} size={54} color={mix(r.color, '#ffffff', 0.35)} />
    <Img src={a(`${r.icon}.png`)} style={{width: 62, height: 62, objectFit: 'contain', marginLeft: 8}} />
    <Label text={r.map} size={54} />
  </div>
);

const Option: React.FC<{o: any; i: number; x: number; y: number; k: number; b: number; res: number; right: boolean; pct: number}> = ({o, i, x, y, k, b, res, right, pct}) => {
  const w = 308, c = ['#ffb21e', '#36b6ff', '#b65cff'][i];
  const col = res > 0 ? (right ? GREEN : RED) : c;
  const bob = res > 0 ? 0 : 7 * Math.sin(b * Math.PI + i * 2.1);
  return (
    <div style={{position: 'absolute', left: x - w / 2, top: y, width: w, height: 392, transform: `translateY(${(1 - clamp(k)) * 500 + bob}px) scale(${(0.8 + 0.2 * k) * (res > 0 ? (right ? 1 + 0.07 * res : 1 - 0.07 * res) : 1)}) rotate(${(1 - clamp(k)) * (i - 1) * 16}deg)`, zIndex: right ? 3 : 1}}>
      <div style={{position: 'absolute', inset: 0, borderRadius: 34, background: `linear-gradient(180deg, ${mix(col, '#fff', 0.3)} 0%, ${col} 45%, ${shade(col, 0.6)} 100%)`, boxShadow: `0 0 0 8px ${INK}, 0 16px 0 8px ${DEEP}${right && res > 0 ? `, 0 0 70px 26px ${alpha(GREEN, 0.75 * clamp(res))}` : ''}`}} />
      <div style={{position: 'absolute', left: 22, top: 22, width: w - 44, height: w - 44, borderRadius: 22, overflow: 'hidden', boxShadow: `0 0 0 6px ${INK}`}}>
        <Img src={a(`f_${o.k}.webp`)} style={{width: '100%', height: '100%', filter: res > 0 && !right ? 'grayscale(0.85) brightness(0.6)' : 'none'}} />
      </div>
      <div style={{position: 'absolute', left: 0, right: 0, top: w + 34, display: 'flex', justifyContent: 'center', transform: 'translateY(-50%)'}}><Label text={o.n} size={o.n.length > 6 ? 54 : 66} /></div>
      {res <= 0 && <div style={{position: 'absolute', left: -14, top: -20, width: 96, height: 96, borderRadius: 30, transform: 'rotate(-8deg)', background: `linear-gradient(180deg,#fff,#d9defa)`, boxShadow: `0 0 0 7px ${INK}, 0 8px 0 7px ${DEEP}`, display: 'flex', alignItems: 'center', justifyContent: 'center'}}><span style={{fontFamily: HEAD, fontSize: 68, color: shade(c, 0.75), paddingTop: 6}}>{'ABC'[i]}</span></div>}
      {res > 0 && <div style={{position: 'absolute', left: w / 2, top: 150, transform: `translate(-50%,-50%) scale(${res}) rotate(-5deg)`}}><Label text={`${Math.round(pct)}%`} size={128} color={right ? '#eafff3' : '#ffd9de'} stroke={22} /></div>}
    </div>
  );
};

const Round: React.FC<S> = ({seg, plan, f, b, t, spb}) => {
  const r = plan.rounds[seg.i], right = r.opts[r.right];
  const at = (x: number) => x * spb;
  if (b >= SHOW) return <Answer r={r} f={f - at(SHOW)} b={b - SHOW} t={t} spb={spb} />;
  const step = clamp(Math.floor((b - COUNT_AT) / TICK), 0, N - 1);
  const n = b < COUNT_AT ? N : N - step;
  const hit = b < COUNT_AT ? 0 : Math.max(0, 1 - ((b - COUNT_AT) % TICK) * 2.2) * (b < TAP ? 1 : 0);
  const left = 1 - clamp((b - COUNT_AT) / (TICK * N));
  const hot = b < COUNT_AT ? 0 : clamp((b - (COUNT_AT + TICK * 2)) / 0.5);
  const tense = clamp((b - (TAP - 3)) / 3) * (b < TAP ? 1 : 0);
  const open = sp(f - at(TAP) - 2, 13, 1.1), shown = f > at(TAP) + 2;
  const won = f - at(PICK);
  const go = inOut(won / 12), res = pop(f, at(PICK) + 5, 9, 2.4);
  const now = Math.round(lerp(r.base, right.p, go));
  const red = lerp(0, 1, go);
  const slam = [0, 1, 2].map((i) => pop(f, at(1 + i * 0.75), 8, 1.4));
  const shake = [0, 1, 2].reduce((m, i) => Math.max(m, 1 - Math.abs(f - at(1 + i * 0.75) - 5) / 4), 0);
  const jolt = Math.max(0, shake) * 10 + tense * 5 * beatPulse(b);
  const spin = r.opts[Math.floor(f / 5) % 3].k;
  const rowY = PY + (48 + 211.5) * PK, meterY = PY + (48 + 127) * PK;
  return (
    <AbsoluteFill>
      <Backdrop color={r.bg} t={t} rays={0.5} cy={900} dark />
      <Img src={a(`map${seg.i}.webp`)} style={{position: 'absolute', left: -150, top: 120 - 70 * clamp(b / 16), width: 1380, opacity: 0.2, transform: 'rotate(-7deg)', maxWidth: 'none'}} />
      <AbsoluteFill style={{transform: `translate(${(random(`x${Math.floor(f)}`) - 0.5) * jolt}px, ${(random(`y${Math.floor(f)}`) - 0.5) * jolt}px)`}}>
        <Header r={r} f={f} />
        <TimeBar y={258} n={n} left={left} hot={hot} hit={hit} />
        <Block y={392} h={292} side="blue" tag="YOU" x={(1 - outCubic(f / 9)) * -1100}>
          <Tile side="blue" face={r.allies[0]} k={1} size={272} b={b} />
          <Tile side="blue" face={r.allies[1]} k={1} size={272} b={b} />
          <Tile side="blue" hot k={1} size={272} b={b} spin={b > 3 ? spin : undefined} />
        </Block>
        <Block y={716} h={292} side="red" tag="THEM" x={(1 - outCubic((f - 3) / 9)) * 1100}>
          {r.enemies.map((e: string, i: number) => <Tile key={e} side="red" face={e} k={slam[i]} size={272} b={b} />)}
        </Block>
        <div style={{position: 'absolute', left: W / 2, top: 700, transform: `translate(-50%,-50%) scale(${pop(f, 8, 9, 2)})`}}><Label text="VS" size={104} stroke={20} /></div>
        {slam.map((s, i) => <Sparks key={i} x={262 + i * 308} y={860} f={f - at(1 + i * 0.75) - 4} n={12} r={260} color="#ff9aa5" />)}
      </AbsoluteFill>
      {!shown && <Title text={b < TAP - 2 * TICK ? 'YOUR PICK?' : 'LAST CHANCE'} size={92} frame={f} at={b < TAP - 2 * TICK ? at(3) : at(TAP - 2 * TICK)} stagger={0.5} gold={b >= TAP - 2 * TICK} y={1082} pop={1 + 0.04 * beatPulse(b)} />}
      <SpeedLines t={t} a={0.5 * tense} cy={1000} />
      {/* the bubble, waiting at the edge as it does in the game */}
      {open < 0.6 && b > 3.4 && <Orb src="a/face.png" x={BX} y={BY} d={142 * pop(f, at(3.4), 10, 2)} t={t} glow={0.35 + 0.5 * tense * beatPulse(b)} press={clamp(1 - Math.abs(f - at(TAP)) / 4)} rot={4 * Math.sin(t * 4)} />}
      {b > TAP - 2 && open < 0.4 && <Chip text="ASK THE APP" color="#3c46ff" size={66} x={628} y={BY} scale={pop(f, at(TAP - 1.8), 9)} rot={-2} />}
      <Touch x={BX} y={BY} f={Math.round(f - at(TAP))} r={78} />
      <div style={{position: 'absolute', inset: 0, background: `rgba(3,5,18,${0.62 * clamp(open)})`}} />
      {shown && (
        <div style={{position: 'absolute', left: PX, top: PY, width: PW, height: PH, transformOrigin: `${BX - PX}px ${BY - PY}px`, transform: `scale(${open})`, opacity: clamp(open * 3)}}>
          <AppPanel w={PW} h={PH} line="Owned">
            <Img src={a(`d${seg.i}a.webp`)} style={{position: 'absolute', left: 0, top: 0, width: PW}} />
            <Img src={a(`d${seg.i}b.webp`)} style={{position: 'absolute', left: 0, top: 0, width: PW, opacity: clamp(won / 4)}} />
          </AppPanel>
          {/* the app's first pick */}
          <div style={{position: 'absolute', left: 16, top: rowY - PY - 40, width: PW - 32, height: 80, borderRadius: 16, opacity: won < 10 ? clamp((f - at(TAP) - 10) / 6) : 0, boxShadow: `0 0 0 ${6 + 4 * beatPulse(b)}px ${CALM}, 0 0 46px 12px rgba(255,210,63,0.5)`}} />
        </div>
      )}
      <Touch x={300} y={rowY} f={Math.round(won)} r={72} />
      {/* the win chance lifts off the panel */}
      {won > 0 && (
        <div style={{position: 'absolute', left: W / 2, top: meterY, transform: `translate(-50%,-50%) scale(${pop(f, at(PICK), 9, 2) * (1 + 0.16 * Math.max(0, 1 - Math.abs(won - 13) / 5))})`, padding: '10px 48px 18px', borderRadius: 44, whiteSpace: 'nowrap', background: `linear-gradient(180deg, ${mix(mix(RED, GREEN, red), '#ffffff', 0.2)}, ${shade(mix(RED, GREEN, red), 0.7)})`, boxShadow: `0 0 0 9px ${INK}, 0 16px 0 9px ${DEEP}, 0 0 90px 30px ${alpha(mix(RED, GREEN, red), 0.55)}`}}>
          <Label text={`${now}%`} size={190} stroke={24} /><Label text=" TO WIN" size={76} stroke={14} />
        </div>
      )}
      {r.opts.map((o: any, i: number) => <Option key={o.k} o={o} i={i} x={W / 2 + (i - 1) * 338} y={1154} k={pop(f, at(3.1 + i * 0.28), 10, 1.5)} b={b} res={won > 5 ? res : 0} right={i === r.right} pct={o.p} />)}
      <Shock x={W / 2} y={meterY} f={won - 12} color="#aaffcf" r={760} />
      <Flash f={won - 12} len={5} a={0.25} />
    </AbsoluteFill>
  );
};

/** The answer: the brawler itself, the number, and what the others gave. */
const Answer: React.FC<{r: any; f: number; b: number; t: number; spb: number}> = ({r, f, b, t, spb}) => {
  const o = r.opts[r.right], k = pop(f, -1, 10, 1.5), y = 730;
  const trap = r.trap && b > 2.4;
  return (
    <AbsoluteFill>
      <Backdrop color={trap ? '#b3122e' : r.win} t={t * 1.4} rays={1} cy={y} />
      <Halo x={W / 2} y={y} r={700} color={trap ? '#ff9aa5' : '#fff0b0'} a={0.9} />
      {!trap && (
        <>
          <div style={{position: 'absolute', left: W / 2, top: y, width: 0, height: 0, transform: `translate(${14 * Math.sin(t * 2)}px, ${(1 - clamp(k)) * 300}px) scale(${0.5 + 0.5 * k + 0.02 * beatPulse(b)}) rotate(${(1 - clamp(k)) * -10}deg)`}}>
            <Img src={a(`m_${o.k}.webp`)} style={{position: 'absolute', left: -500, top: -500, width: 1000, height: 1000, objectFit: 'contain'}} />
          </div>
          <Burst f={f - 2} x={W / 2} y={y} />
          <Confetti t={f / 30 + 0.9} />
          <Title text={o.n} size={250} gold frame={f} at={2} stagger={1} y={1275} glow={shade(r.win, 0.4)} maxWidth={900} />
          <Chip text={`${Math.round(o.p)}% TO WIN`} color={GREEN} size={84} x={W / 2} y={1438} scale={pop(f, 0.7 * spb, 9)} rot={-2} />
          <Chip text={`PICKED ${o.n}? +1`} color="#3c46ff" size={52} x={W / 2} y={1560} scale={pop(f, 1.5 * spb, 9)} />
        </>
      )}
      {trap && (
        <>
          <div style={{position: 'absolute', left: W / 2, top: 760, width: 0, height: 0, transform: `scale(${0.6 + 0.4 * pop(f, 2.4 * spb, 9, 1.6)}) rotate(${-4 + 2 * Math.sin(t * 3)}deg)`}}>
            <Img src={a(`m_${r.trap.k}.webp`)} style={{position: 'absolute', left: -450, top: -450, width: 900, height: 900, objectFit: 'contain', filter: 'grayscale(0.55) brightness(0.8)'}} />
          </div>
          <Title text={`${r.trap.n} IS S TIER HERE`} size={110} frame={f} at={2.4 * spb - 4} stagger={0.3} y={200} />
          <Title text="NOT IN THIS DRAFT" size={120} gold frame={f} at={3.4 * spb} stagger={0.3} y={1290} glow="#4a0010" />
          <Chip text={`${Math.round(r.trap.p)}% TO WIN`} color={RED} size={92} x={W / 2} y={1460} scale={pop(f, 3.9 * spb, 9)} rot={-3} />
          <Flash f={f - 2.4 * spb} len={5} color="#ff3d55" a={0.5} />
        </>
      )}
      {!trap && <Header r={r} f={20} />}
      <Flare f={f - 1} y={y} color="#ffe45a" />
      <Flash f={f} len={5} a={0.55} />
    </AbsoluteFill>
  );
};

// -------------------------------------------- it floats over the real game
const GW = 1616, GH = 720, PAN = {x: 685, y: 2, w: 804, h: 656}, BUB = {x: 1562, y: 185};
const Proof: React.FC<S> = ({f, b, t, seg, spb}) => {
  const n = Math.min(812, 727 + Math.floor(f * 0.82));
  const z = inOut((f - 2.1 * spb) / (1.2 * spb)), open = sp(f - 1.7 * spb, 13, 1.1), ban = f - 5 * spb;
  const s = lerp(0.64, 1.2, z) + 0.0004 * f;
  const px = PAN.x + PAN.w / 2 - GW / 2, py = PAN.y + PAN.h / 2 - GH / 2;
  return (
    <AbsoluteFill>
      <Backdrop color="#5b3df0" t={t} rays={0.7} cy={930} dark />
      <Halo x={W / 2} y={950} r={680} color="#9c86ff" a={0.6} />
      <Device w={GW} h={GH} x={W / 2 - px * s * z} y={(1 - z) * 900 + z * (975 - py * s)} s={s} rx={(1 - z) * 6} ry={(1 - z) * -12 + 1.5 * Math.sin(t * 1.4)} rz={(1 - z) * -3} light={0.5}>
        <Img src={staticFile(`g/0${n}.webp`)} style={{position: 'absolute', left: 0, top: 0, width: GW, height: GH}} />
        <div style={{position: 'absolute', inset: 0, background: `rgba(4,6,18,${0.4 * clamp(open)})`}} />
        {f < 1.6 * spb && <div style={{position: 'absolute', left: BUB.x - 78, top: BUB.y - 78, width: 156, height: 156, borderRadius: '50%', border: '9px solid #fff', boxShadow: '0 0 40px 10px rgba(255,255,255,0.6)', boxSizing: 'border-box', transform: `scale(${1 + 0.14 * Math.sin(t * 13)})`}} />}
        {open > 0.01 && (
          <div style={{position: 'absolute', left: PAN.x, top: PAN.y, width: PAN.w, height: PAN.h, transformOrigin: `${BUB.x - PAN.x}px ${BUB.y - PAN.y}px`, transform: `scale(${open})`, opacity: clamp(open * 3)}}>
            <AppPanel w={PAN.w} h={PAN.h} line="Owned">
              <Img src={a('mpick.webp')} style={{position: 'absolute', left: 0, top: 0, width: PAN.w}} />
              <Img src={a('mban.webp')} style={{position: 'absolute', left: 0, top: 0, width: PAN.w, opacity: clamp(ban / 4)}} />
            </AppPanel>
            <Touch x={PAN.w * 0.2} y={PAN.h * 0.413} f={Math.round(ban)} r={46} />
          </div>
        )}
        <Touch x={BUB.x} y={BUB.y} f={Math.round(f - 1.6 * spb)} r={64} />
      </Device>
      <Title text="IT FLOATS OVER" size={124} frame={f + 5} stagger={0.4} y={232} />
      <Title text="YOUR REAL DRAFT" size={124} gold frame={f} at={5} stagger={0.4} y={372} glow="#1d1060" />
      <div style={{position: 'absolute', left: 0, right: 0, top: 1560, display: 'flex', justifyContent: 'center', gap: 34, transform: 'translateY(-50%)'}}>
        {['BEST PICKS', 'BEST BANS'].map((w, i) => {
          const on = (ban > 0 ? 1 : 0) === i, k = pop(f, (2.4 + i * 0.4) * spb, 9);
          return <div key={w} style={{transform: `scale(${k * (on ? 1.06 : 0.94)})`, padding: '16px 38px 22px', borderRadius: 999, background: on ? `linear-gradient(180deg, ${i ? '#ff8a99' : '#fff0a8'}, ${i ? RED : '#ffb21e'})` : 'rgba(10,12,30,0.85)', boxShadow: `0 0 0 6px ${on ? '#fff' : INK}, 0 0 0 12px ${INK}`, opacity: on ? 1 : 0.65}}><Label text={w} size={60} /></div>;
        })}
      </div>
    </AbsoluteFill>
  );
};

// ------------------------------------------------------------ your own card
const CW = 826, CH = 1226;
const Card: React.FC<S> = ({f, b, t, spb}) => {
  const turn = 2.1 * spb, u = inOut((f - turn) / 13), ang = 180 * u, front = ang > 90;
  const charge = clamp(f / turn) * (1 - u);
  const split = inOut((f - 4.7 * spb) / 12);
  const glint = ((f - turn - 12) / 24);
  const s = lerp(0.82, 0.67, split) * (1 + 0.05 * charge) * pop(f, -4, 10, 1.3) + 0.06 * Math.max(0, 1 - Math.abs(f - turn - 13) / 6);
  const y = 900;
  return (
    <AbsoluteFill>
      <Backdrop color={front ? '#d98a10' : '#2f49e0'} t={t * 1.3} rays={0.6 + 0.4 * charge} cy={y} />
      <Halo x={W / 2} y={y} r={620 + 200 * charge} color="#ffe9a0" a={0.35 + 0.6 * charge} />
      {split > 0 && (
        <div style={{position: 'absolute', left: W / 2 + 250 * split, top: y + 14, width: 0, height: 0, transform: `scale(${0.64 * clamp(split * 1.4)}) rotate(${9 * split}deg)`}}>
          <Img src={a('c87.png')} style={{position: 'absolute', left: -CW / 2, top: -CH / 2, width: CW}} />
        </div>
      )}
      <div style={{position: 'absolute', left: W / 2 - 236 * split, top: y, width: 0, height: 0, perspective: 2200}}>
        <div style={{position: 'absolute', left: -CW / 2, top: -CH / 2, width: CW, height: CH, transform: `scale(${s}) rotateY(${front ? ang - 180 : ang}deg) rotate(${-7 * split + charge * 2.4 * Math.sin(f * 1.9)}deg)`}}>
          <Img src={a(front ? 'c84.png' : 'cback.png')} style={{width: CW, height: CH}} />
          {front && glint > 0 && glint < 1 && <div style={{position: 'absolute', inset: 0, WebkitMaskImage: `url(${a('c84.png')})`, WebkitMaskSize: '100% 100%', overflow: 'hidden'}}><div style={{position: 'absolute', top: -300, left: -500 + glint * 1700, width: 260, height: 1900, transform: 'rotate(20deg)', background: 'linear-gradient(90deg, transparent, rgba(255,255,255,0.75), transparent)'}} /></div>}
        </div>
      </div>
      <Burst f={f - turn - 8} x={W / 2} y={y} />
      <Sparks x={W / 2} y={y} f={f - turn - 8} n={30} r={760} />
      <Flash f={f - turn - 7} len={6} a={0.6} />
      <Title text={split > 0.3 ? 'BEAT YOUR FRIENDS' : front ? 'YOUR PLAYER CARD' : 'WHAT\'S YOUR'} size={split > 0.3 ? 116 : 124} frame={split > 0.3 ? f : front ? f : f + 5} at={split > 0.3 ? 4.9 * spb : front ? turn + 7 : 0} stagger={0.35} y={190} />
      {!front && <Title text="NUMBER?" size={190} gold frame={f} at={5} stagger={0.5} y={330} glow="#10185e" />}
      {front && <Title text="FROM YOUR REAL GAMES" size={88} gold frame={f} at={turn + 14} stagger={0.2} y={318} />}
      <Chip text="NEW IN 2.0" color={RED} size={58} x={W / 2} y={1530} scale={pop(f, turn + 18, 9)} rot={-3} />
    </AbsoluteFill>
  );
};

// --------------------------------------------------------- where to get it
const Get: React.FC<S> = ({f, b, t, spb}) => {
  const k = pop(f, 1, 11, 1.8), y = 400;
  return (
    <AbsoluteFill>
      <Backdrop color="#3c46ff" t={t} rays={0.95} cy={y} />
      <Halo x={W / 2} y={y} r={520} color="#fff0b0" a={0.85} />
      <Shock x={W / 2} y={y} f={f - 2} color="#ffe45a" r={760} />
      <div style={{position: 'absolute', left: W / 2, top: y, transform: `translate(-50%,-50%) scale(${k * (1 + 0.03 * beatPulse(b))}) rotate(${(1 - clamp(k)) * -24 + 3 * Math.sin(t * 2)}deg)`}}>
        <div style={{borderRadius: 82, boxShadow: `0 0 0 9px ${INK}, 0 0 0 18px #fff, 0 26px 0 18px ${DEEP}`}}><Logo size={330} /></div>
      </div>
      <Sparks x={W / 2} y={y} f={f - 3} n={26} r={620} />
      <Title text="BRAWLZONE" size={138} frame={f} at={0.4 * spb} stagger={0.4} y={688} />
      <Title text="BUBBLE" size={200} gold frame={f} at={0.8 * spb} stagger={0.5} y={838} glow="#141a66" />
      <div style={{position: 'absolute', left: W / 2, top: 1022, transform: `translate(-50%,-50%) scale(${pop(f, 1.7 * spb, 10, 2) * (1 + 0.03 * beatPulse(b))})`, display: 'flex', alignItems: 'center', gap: 26, padding: '24px 54px 28px 44px', borderRadius: 999, background: 'linear-gradient(180deg, #ffffff, #dfe6fb)', boxShadow: `0 0 0 8px ${INK}, 0 16px 0 8px ${DEEP}`}}>
        <svg width={70} height={76} viewBox="0 0 64 70"><path d="M4 4 L36 35 L4 66 Z" fill="#00c3ff" /><path d="M4 4 L47 26 L36 35 Z" fill="#00e676" /><path d="M4 66 L47 44 L36 35 Z" fill="#ff3d4f" /><path d="M36 35 L47 26 L62 35 L47 44 Z" fill="#ffc400" /></svg>
        <span style={{fontFamily: BODY, fontSize: 70, color: '#12162e', whiteSpace: 'nowrap'}}>Free on Google Play</span>
      </div>
      <Title text="HOW MANY DID YOU GET?" size={104} frame={f} at={3.2 * spb} stagger={0.25} y={1222} />
      {[0, 1, 2, 3].map((n) => {
        const q = pop(f, (4.2 + n * 0.5) * spb, 9, 2.2), c = ['#ff3d55', '#ff8c28', '#36b6ff', GREEN][n];
        const wave = Math.max(0, 1 - Math.abs(((b - 6.4) % 4) - n) * 2) * (b > 6.4 ? 1 : 0);
        return (
          <div key={n} style={{position: 'absolute', left: W / 2 + (n - 1.5) * 222, top: 1416, width: 190, height: 206, marginLeft: -95, marginTop: -103, transform: `scale(${q * (1 + 0.12 * wave)}) rotate(${(n - 1.5) * 2.5}deg)`, borderRadius: 40, background: `linear-gradient(180deg, ${mix(c, '#fff', 0.35)}, ${c} 48%, ${shade(c, 0.65)})`, boxShadow: `0 0 0 8px ${INK}, 0 15px 0 8px ${DEEP}, inset 0 6px 0 rgba(255,255,255,0.35)`, display: 'flex', alignItems: 'center', justifyContent: 'center', paddingTop: 10, boxSizing: 'border-box'}}>
            <Label text={`${n}/3`} size={92} stroke={14} />
          </div>
        );
      })}
      <Flare f={f - 1} y={y} color="#ffe45a" />
    </AbsoluteFill>
  );
};

const SCENES: Record<string, React.FC<S>> = {hook: Hook, round: Round, proof: Proof, card: Card, get: Get};
export const OutDraft: React.FC<{plan: any}> = ({plan}) => {
  const raw = useCurrentFrame(), F = (raw * 30) / plan.fps, spb = plan.step * 30;
  const i = Math.max(0, plan.segments.findIndex((s: any) => F < (s.start + s.len) * spb - 1e-6));
  const seg = plan.segments[i], Scene = SCENES[seg.kind], f = F - seg.start * spb;
  let swipe = 0;
  plan.segments.forEach((s: any, j: number) => { const d = F - s.start * spb; if (j && d > -6 && d < 6) swipe = (d + 6) / 12; });
  const k = Math.max(0, 1 - f / 9) * (i ? 1 : 0);
  return (
    <AbsoluteFill style={{background: '#000', overflow: 'hidden'}}>
      <AbsoluteFill style={{transform: `translate(${(random(`a${raw}`) - 0.5) * 16 * k}px, ${(random(`b${raw}`) - 0.5) * 16 * k}px) scale(${1 + 0.06 * k})`}}>
        <Scene key={i} seg={seg} plan={plan} f={f} b={f / spb} t={F / 30} spb={spb} />
      </AbsoluteFill>
      <Swipe p={swipe} />
    </AbsoluteFill>
  );
};
