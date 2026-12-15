// The Bubble app at the end of a Short (2026-12-15, owner: "at the end show
// them the bubble app... show some footage... we should end every video with
// this"). Two scenes: a real draft with the clock running, the bubble tapped,
// the app's own panel on the video's own map at each rank; then where to get
// it. The draft is the owner's recording (deploy/viral/bubble-end), the panel
// is photographed for every video by deploy/viral/bubble-shots.mjs.
import React from 'react';
import {AbsoluteFill, Img, staticFile} from 'remotion';
import {Backdrop, Flare, Halo, Label, Logo, Title} from './fx';
import {APP, Device, Shock, Sparks, Touch, inOut, sp} from './FilmKit';
import {pop} from './Formats';
import {SceneProps} from './Stage';
import {BODY, DEEP, INK, W, alpha, clamp, mix, shade} from './theme';

// The recording's pixels, the panel on it, and the bubble's centre.
const GW = 1616, GH = 720, CLIP = 12, CLIP_FPS = 8;
const PAN = {x: 685, y: 2, w: 804, h: 656}, BUB = {x: 1562, y: 185};
const DP = PAN.w / 460;

const Btn: React.FC<{bg: string; d: string; stroke?: boolean}> = ({bg, d, stroke}) => (
  <div style={{width: 32 * DP, height: 32 * DP, marginLeft: 6 * DP, borderRadius: 10 * DP, border: `${2 * DP}px solid #050A1F`, background: bg, display: 'flex', alignItems: 'center', justifyContent: 'center', boxSizing: 'border-box'}}>
    <svg viewBox="0 0 24 24" width={18 * DP} height={18 * DP}><path d={d} fill={stroke ? 'none' : '#fff'} stroke={stroke ? '#fff' : 'none'} strokeWidth={3.2} strokeLinecap="round" /></svg>
  </div>
);

/** The app's bar (PanelBar.kt) over the page as photographed. */
const Panel: React.FC<{plan: any; now: number; since: number}> = ({plan, now, since}) => (
  <div style={{position: 'absolute', inset: 0, borderRadius: 24 * DP, overflow: 'hidden', background: APP.bg, boxShadow: `0 0 0 4px #e6a72f, 0 24px 70px rgba(0,0,0,0.75)`}}>
    <div style={{position: 'absolute', left: 0, right: 0, top: 0, height: 48 * DP, background: `radial-gradient(${552 * DP}px ${228 * DP}px at 50% 0, #2A3F9E 0%, #162257 48%, #0A1233 100%)`}}>
      <div style={{position: 'absolute', left: PAN.w / 2 - 18 * DP, top: 4 * DP, width: 36 * DP, height: 4 * DP, borderRadius: 9, background: 'rgba(255,255,255,0.4)'}} />
      <div style={{display: 'flex', alignItems: 'center', height: '100%', boxSizing: 'border-box', padding: `${10 * DP}px ${8 * DP}px ${4 * DP}px ${12 * DP}px`}}>
        <div style={{width: 30 * DP, height: 30 * DP, borderRadius: '50%', overflow: 'hidden', boxShadow: '0 0 0 3px #ffc53d'}}><Img src={staticFile('app/face.png')} style={{width: 43 * DP, margin: -6.5 * DP, maxWidth: 'none'}} /></div>
        <div style={{flex: 1, paddingLeft: 9 * DP}}>
          <div style={{fontFamily: BODY, fontSize: 15 * DP, lineHeight: 1.05, color: '#f4f7ff'}}>Bot</div>
          <div style={{fontFamily: 'Arial, sans-serif', fontSize: 11 * DP, lineHeight: 1.2, marginTop: 2 * DP, color: '#ffc53d'}}>{plan.app.line || 'Owned'}</div>
        </div>
        <Btn bg="linear-gradient(#C9A8FF,#7A4CFF)" stroke d="M4.2,10.6a6.4,6.4 0 1,0 12.8,0a6.4,6.4 0 1,0 -12.8,0M15.6,15.6L20.4,20.4" />
        <Btn bg="linear-gradient(#2C3E86,#1A2759)" d="M9.9,5a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0M9.9,12a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0M9.9,19a2.1,2.1 0 1,0 4.2,0a2.1,2.1 0 1,0 -4.2,0" />
        <Btn bg="linear-gradient(#2C3E86,#1A2759)" d="M6.4,5L12,10.6L17.6,5L19,6.4L13.4,12L19,17.6L17.6,19L12,13.4L6.4,19L5,17.6L10.6,12L5,6.4Z" />
      </div>
    </div>
    {plan.app.shots.map((s: any, i: number) => i <= now && (
      <Img key={i} src={staticFile(s.img)} style={{position: 'absolute', left: 0, top: 48 * DP, width: PAN.w, opacity: i < now ? 1 : i ? clamp(since / 5) : 1, transform: `translateY(${i === now && i ? (1 - inOut(since / 8)) * 26 : 0}px)`}} />
    ))}
    {now > 0 && <div style={{position: 'absolute', inset: 0, background: '#fff', opacity: 0.22 * (1 - clamp(since / 7))}} />}
  </div>
);

// Everything below is a share of the scene's length, so it holds for any
// track's beat; make.py puts the sounds at the same moments.
const TAP = 0.2, OPEN = 0.22, ZOOM = 0.25;
/** When each rank's list comes up. */
const APP_AT = [OPEN, 0.55, 0.78];

export const AppDraft: React.FC<SceneProps> = ({plan, seg, frame, t, spb}) => {
  const len = seg.len * spb;
  const col = plan.map?.color || '#5b3df0';
  const clip = Math.min(CLIP - 1, Math.floor((frame / plan.fps) * CLIP_FPS));
  const z = inOut((frame - len * ZOOM) / (len * 0.13));
  const open = sp(frame - len * OPEN, 13, 1.1);
  let now = 0;
  APP_AT.forEach((b, i) => { if (frame >= Math.round(len * b)) now = i; });
  const since = frame - Math.round(len * APP_AT[now]);
  const s = 0.64 + (1.235 - 0.64) * z + 0.012 * clamp(frame / 200);
  // Wide, the phone sits in the middle; then the panel's centre does.
  const px = PAN.x + PAN.w / 2 - GW / 2, py = PAN.y + PAN.h / 2 - GH / 2;
  const x = W / 2 - px * s * z, y = (1 - z) * 880 + z * (965 - py * s);
  const knock = Math.max(0, 1 - Math.abs(frame - len * TAP) / 4);
  return (
    <AbsoluteFill>
      <Backdrop color={col} t={t} rays={0.6} cy={900} dark />
      <Halo x={W / 2} y={940} r={640} color={mix(col, '#fff', 0.3)} a={0.55} />
      <Device w={GW} h={GH} x={x} y={y} s={s} rx={(1 - z) * 5} ry={(1 - z) * -9 + 1.2 * Math.sin(t * 1.3)} rz={(1 - z) * -2.5} light={0.5}>
        <Img src={staticFile(`app/d${String(clip).padStart(2, '0')}.webp`)} style={{position: 'absolute', left: 0, top: 0, width: GW, height: GH}} />
        <div style={{position: 'absolute', inset: 0, background: `rgba(4,6,18,${0.45 * clamp(open)})`}} />
        {frame < len * TAP && <div style={{position: 'absolute', left: BUB.x - 74, top: BUB.y - 74, width: 148, height: 148, borderRadius: '50%', border: `${7 + 3 * Math.sin(t * 12)}px solid #fff`, boxShadow: '0 0 40px 10px rgba(255,255,255,0.6)', boxSizing: 'border-box', transform: `scale(${1 + 0.12 * Math.sin(t * 12)})`}} />}
        {open > 0.01 && (
          <div style={{position: 'absolute', left: PAN.x, top: PAN.y, width: PAN.w, height: PAN.h, transformOrigin: `${BUB.x - PAN.x}px ${BUB.y - PAN.y}px`, transform: `scale(${open})`, opacity: clamp(open * 3)}}>
            <Panel plan={plan} now={now} since={since} />
          </div>
        )}
        <Touch x={BUB.x} y={BUB.y} f={Math.round(frame - len * TAP)} r={62} />
      </Device>
      <Title text="BEST PICKS" size={142} frame={frame + 5} stagger={0.5} y={232} />
      <Title text="IN YOUR DRAFT" size={124} gold frame={frame} at={len * 0.05} stagger={0.4} y={372} glow={shade(col, 0.5)} />
      {/* the ranks, lit as their lists come up */}
      <div style={{position: 'absolute', left: 0, right: 0, top: 1545, display: 'flex', justifyContent: 'center', gap: 22, transform: `translateY(-50%) scale(${pop(frame, len * (OPEN + 0.06), 10, 1.6)})`}}>
        {plan.app.shots.map((r: any, i: number) => {
          const on = i === now, c = r.color || '#ffc53d';
          return (
            <div key={i} style={{display: 'flex', alignItems: 'center', gap: 10, padding: '10px 26px 12px 14px', borderRadius: 999, opacity: on ? 1 : 0.6, transform: `scale(${on ? 1.06 + 0.1 * Math.max(0, 1 - since / 6) : 1})`,
              background: on ? `linear-gradient(180deg, ${mix(c, '#fff', 0.25)}, ${shade(c, 0.8)})` : 'rgba(10,12,30,0.85)', boxShadow: `0 0 0 5px ${on ? '#fff' : INK}`}}>
              <Img src={staticFile(r.badge)} style={{width: 58, height: 58, objectFit: 'contain'}} />
              <Label text={r.word} size={42} />
            </div>
          );
        })}
      </div>
      <div style={{position: 'absolute', left: W / 2, top: 1655, whiteSpace: 'nowrap', transform: 'translate(-50%,-50%)', opacity: clamp((frame - len * (OPEN + 0.12)) / 8)}}><Label text="THE BUBBLE APP FLOATS OVER THE GAME" size={42} color="#fff1c9" stroke={6} /></div>
      {knock > 0 && <AbsoluteFill style={{background: alpha('#ffffff', 0.12 * knock)}} />}
    </AbsoluteFill>
  );
};

const Play: React.FC<{k: number}> = ({k}) => (
  <div style={{position: 'absolute', left: W / 2, top: 1170, transform: `translate(-50%,-50%) scale(${k})`, display: 'flex', alignItems: 'center', gap: 26, padding: '26px 56px 30px 46px', borderRadius: 999, background: 'linear-gradient(180deg, #ffffff, #dfe6fb)', boxShadow: `0 0 0 8px ${INK}, 0 16px 0 8px ${DEEP}`}}>
    <svg width={74} height={80} viewBox="0 0 64 70"><path d="M4 4 L36 35 L4 66 Z" fill="#00c3ff" /><path d="M4 4 L47 26 L36 35 Z" fill="#00e676" /><path d="M4 66 L47 44 L36 35 Z" fill="#ff3d4f" /><path d="M36 35 L47 26 L62 35 L47 44 Z" fill="#ffc400" /></svg>
    <span style={{fontFamily: BODY, fontSize: 74, color: '#12162e', whiteSpace: 'nowrap'}}>Free on Google Play</span>
  </div>
);

/** Where to get it, and the question the video ends on (seg.ask: two lines). */
export const AppGet: React.FC<SceneProps> = ({plan, seg, frame, t, spb}) => {
  const col = plan.map?.color || '#5b3df0';
  const len = seg.len * spb, k = pop(frame, 1, 11, 1.8);
  const ask: string[] = seg.ask || [];
  return (
    <AbsoluteFill>
      <Backdrop color={col} t={t} rays={0.9} cy={470} />
      <Halo x={W / 2} y={470} r={520} color="#fff0b0" a={0.85} />
      <Shock x={W / 2} y={470} f={frame - 2} color="#ffe45a" r={760} />
      <div style={{position: 'absolute', left: W / 2, top: 470, transform: `translate(-50%,-50%) scale(${k * (1 + 0.02 * Math.sin(t * 5))}) rotate(${(1 - clamp(k)) * -24 + 3 * Math.sin(t * 2)}deg)`}}>
        <div style={{borderRadius: 92, boxShadow: `0 0 0 9px ${INK}, 0 0 0 18px #fff, 0 26px 0 18px ${DEEP}`}}><Logo size={360} /></div>
      </div>
      <Sparks x={W / 2} y={470} f={frame - 3} n={26} r={620} />
      <Title text="BRAWLZONE" size={150} frame={frame} at={len * 0.05} stagger={0.4} y={790} />
      <Title text="BUBBLE" size={210} gold frame={frame} at={len * 0.1} stagger={0.5} y={950} glow={shade(col, 0.45)} />
      <Play k={pop(frame, len * 0.2, 10, 2) * (1 + 0.025 * Math.sin(t * 6))} />
      {ask[0] && <Title text={ask[0]} size={112} frame={frame} at={len * 0.38} stagger={0.4} y={1400} />}
      {ask[1] && <Title text={ask[1]} size={112} gold frame={frame} at={len * 0.45} stagger={0.4} y={1530} />}
      <Flare f={frame - 1} y={470} color="#ffe45a" />
    </AbsoluteFill>
  );
};
