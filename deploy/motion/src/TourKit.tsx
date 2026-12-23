// The app tour's building blocks (2026-12-10, owner: "go through the pages, show
// what it can do, professional"). A clean film cut to music: flat colour fields,
// the bubble as the thread that opens each chapter, a straight phone that walks
// the real pages, and the real cards coming out of it. No voice, no outlines on
// the type, no blur filters (they make a render crawl).
import React from 'react';
import {Img, staticFile} from 'remotion';
import {BODY, H, HEAD, W, alpha, clamp, mix} from './theme';

export const NAVY = '#0B1440';
export const GOLD = '#FFC62E';
export const WHITE = '#FFFFFF';
export const RED = '#FF3150';

/** Seconds since a beat, given the film's clock (b = the beat we are on). */
export const since = (b: number, at: number, spb: number) => (b - at) * spb;
export const lerp = (a: number, b: number, u: number) => a + (b - a) * u;
export const smooth = (u: number) => { const x = clamp(u); return x * x * x * (x * (x * 6 - 15) + 10); };
export const outExpo = (u: number) => (u <= 0 ? 0 : u >= 1 ? 1 : 1 - Math.pow(2, -10 * u));
export const inCubic = (u: number) => clamp(u) ** 3;
/** A spring from 0 to 1, t in seconds: w is how quick, z how little it bounces. */
export const spring = (t: number, w = 15, z = 0.62) => {
  if (t <= 0) return 0;
  const d = w * Math.sqrt(1 - z * z);
  return 1 - Math.exp(-z * w * t) * (Math.cos(d * t) + ((z * w) / d) * Math.sin(d * t));
};
/** A short hit that dies away: for knocks and beat pulses. */
export const punch = (t: number, len = 0.28) => (t < 0 || t > len ? 0 : Math.pow(1 - t / len, 2.2));

/** Keyframes over beats: [[beat, value…]…] with a smooth move that lasts `move` beats into each key. */
export const track = (b: number, keys: {at: number; v: number[]; move?: number}[]) => {
  let v = keys[0].v;
  for (let i = 1; i < keys.length; i++) {
    const k = keys[i], m = k.move ?? 1.6;
    if (b < k.at) break;
    const u = smooth((b - k.at) / m), from = v;
    v = k.v.map((x, j) => lerp(from[j], x, u));
  }
  return v;
};

/** A flat colour field with one soft light and two huge slow circles: depth without texture. */
export const Field: React.FC<{c: string; t: number; hi?: string; lo?: string; cx?: number; cy?: number}> = ({c, t, hi, lo, cx = 540, cy = 760}) => (
  <div style={{position: 'absolute', inset: 0, overflow: 'hidden', background: `radial-gradient(1250px 1250px at ${cx}px ${cy}px, ${hi ?? mix(c, '#ffffff', 0.2)} 0%, ${c} 52%, ${lo ?? mix(c, '#000000', 0.22)} 100%)`}}>
    {[[860, 0.05, 150, 0], [1500, 0.035, 120, 1.7]].map(([d, a, drift, ph], i) => (
      <div key={i} style={{position: 'absolute', left: cx - d / 2 + Math.sin(t * 0.5 + ph) * drift, top: cy - d / 2 + Math.cos(t * 0.42 + ph) * drift * 0.7, width: d, height: d, borderRadius: '50%', border: `${d * 0.09}px solid rgba(255,255,255,${a})`, boxSizing: 'border-box'}} />
    ))}
  </div>
);

/** A scene that opens as a circle from a point, with a bright rim running ahead of it. */
export const Iris: React.FC<{u: number; x?: number; y?: number; rim?: string; children: React.ReactNode}> = ({u, x = 540, y = 960, rim = WHITE, children}) => {
  if (u <= 0) return null;
  const R = Math.hypot(Math.max(x, W - x), Math.max(y, H - y)) + 30;
  const e = u >= 1 ? 1 : Math.pow(clamp(u), 1.9);
  const r = R * e, w = 16 + 60 * (1 - e);
  return (
    <>
      <div style={{position: 'absolute', inset: 0, clipPath: u >= 1 ? undefined : `circle(${r}px at ${x}px ${y}px)`}}>{children}</div>
      {u < 1 && <div style={{position: 'absolute', left: x - r - w / 2, top: y - r - w / 2, width: 2 * r + w, height: 2 * r + w, borderRadius: '50%', border: `${w}px solid ${rim}`, boxSizing: 'border-box', opacity: 1 - e * 0.5}} />}
    </>
  );
};

type Word = {t: string; c?: string};
/**
 * Big type, word by word out of a mask. `lines` is a list of lines, each a string
 * or coloured words; every word lands `step` seconds after the last one.
 */
export const Type: React.FC<{
  lines: (string | Word[])[]; s: number; out?: number; y: number; size?: number; color?: string; step?: number; x?: number; align?: 'left' | 'center'; lead?: number; font?: string; width?: number;
}> = ({lines, s, out, y, size = 170, color = WHITE, step = 0.075, x = 0, align = 'center', lead = 0.94, font = HEAD, width = W}) => {
  if (s < -0.02) return null;
  const gone = out === undefined ? 0 : clamp(out / 0.2);
  if (gone >= 1) return null;
  let n = 0;
  return (
    <div style={{position: 'absolute', left: x, top: y, width, textAlign: align, fontFamily: font, fontSize: size, lineHeight: lead, color, letterSpacing: size * -0.012}}>
      {lines.map((line, i) => {
        const words: Word[] = typeof line === 'string' ? line.split(' ').map((t) => ({t})) : line;
        return (
          <div key={i} style={{whiteSpace: 'nowrap'}}>
            {words.map((w, j) => {
              const k = spring(s - step * n++, 17, 0.74);
              return (
                <span key={j} style={{display: 'inline-block', overflow: 'hidden', verticalAlign: 'top', padding: `${size * 0.1}px ${size * 0.07}px ${size * 0.12}px`, margin: `${-size * 0.1}px ${-size * 0.07}px ${-size * 0.12}px`, marginRight: j < words.length - 1 ? size * 0.2 : -size * 0.07}}>
                  <span style={{display: 'inline-block', color: w.c, transform: `translateY(${(1 - k) * 118 - inCubic(gone) * 125}%) rotate(${(1 - k) * 7}deg)`, transformOrigin: '0% 100%'}}>{w.t}</span>
                </span>
              );
            })}
          </div>
        );
      })}
    </div>
  );
};

/** A small line under a title, in the app's own face. */
export const Note: React.FC<{text: string; s: number; out?: number; y: number; size?: number; color?: string}> = ({text, s, out, y, size = 50, color = 'rgba(255,255,255,0.92)'}) => {
  const k = spring(s, 16, 0.85), g = out === undefined ? 0 : clamp(out / 0.18);
  if (s < 0 || g >= 1) return null;
  return <div style={{position: 'absolute', left: 0, right: 0, top: y, textAlign: 'center', fontFamily: BODY, fontSize: size, color, opacity: clamp(s / 0.12) * (1 - g), transform: `translateY(${(1 - k) * 44}px)`}}>{text}</div>;
};

export type Cut = {src: string; w: number; h: number; x?: number; y?: number; r?: number};

/** A real card from the app, floating: soft shadow, no border of ours. */
export const Card: React.FC<{c: Cut; w: number; x: number; y: number; k?: number; s?: number; rot?: number; o?: number; lift?: number; over?: React.ReactNode; light?: number; style?: React.CSSProperties}> = ({c, w, x, y, k = 1, s = 1, rot = 0, o = 1, lift = 1, over, light, style}) => {
  const h = (w * c.h) / c.w, r = ((c.r ?? 50) * w) / c.w;
  if (k <= 0 || o <= 0) return null;
  return (
    <div style={{position: 'absolute', left: x - w / 2, top: y, width: w, height: h, opacity: o, transform: `scale(${s * k}) rotate(${rot}deg)`, borderRadius: r, boxShadow: lift > 0 ? `0 ${22 * lift}px ${60 * lift}px rgba(4,8,36,${0.42 * Math.min(1, lift)}), 0 ${5 * lift}px ${14 * lift}px rgba(4,8,36,${0.3 * Math.min(1, lift)})` : undefined, ...style}}>
      <Img src={staticFile(c.src)} style={{position: 'absolute', inset: 0, width: '100%', height: '100%', borderRadius: r}} />
      {over}
      {light !== undefined && light > 0 && light < 1 && (
        <div style={{position: 'absolute', inset: 0, borderRadius: r, overflow: 'hidden'}}>
          <div style={{position: 'absolute', top: '-40%', bottom: '-40%', width: '26%', left: `${lerp(-45, 125, light)}%`, transform: 'rotate(16deg)', background: 'linear-gradient(90deg, rgba(255,255,255,0), rgba(255,255,255,0.28), rgba(255,255,255,0))'}} />
        </div>
      )}
    </div>
  );
};

/** A finger: a soft disc that comes down and leaves a ripple. f = seconds since it touched. */
export const Finger: React.FC<{x: number; y: number; f: number; r?: number; dark?: boolean}> = ({x, y, f, r = 62, dark}) => {
  if (f < -0.4 || f > 0.6) return null;
  const down = smooth((f + 0.4) / 0.4), up = f > 0.08 ? clamp((f - 0.08) / 0.3) : 0, c = dark ? '11,20,64' : '255,255,255';
  return (
    <>
      {f > 0 && <div style={{position: 'absolute', left: x - r * (1 + 2.4 * outExpo(f / 0.6)), top: y - r * (1 + 2.4 * outExpo(f / 0.6)), width: 2 * r * (1 + 2.4 * outExpo(f / 0.6)), height: 2 * r * (1 + 2.4 * outExpo(f / 0.6)), borderRadius: '50%', border: `${9 * (1 - f / 0.6)}px solid rgba(${c},${0.85 * (1 - f / 0.6)})`, boxSizing: 'border-box'}} />}
      <div style={{position: 'absolute', left: x - r, top: y - r + (1 - down) * 260, width: 2 * r, height: 2 * r, borderRadius: '50%', background: `rgba(${c},${0.5 * down * (1 - up)})`, border: `5px solid rgba(${c},${0.95 * down * (1 - up)})`, boxSizing: 'border-box', transform: `scale(${1.35 - 0.35 * down - 0.14 * punch(f, 0.2)})`}} />
    </>
  );
};

/** Thin lines thrown out from a point on a hit. */
export const Rays: React.FC<{x: number; y: number; t: number; n?: number; r0?: number; r1?: number; color?: string; len?: number; w?: number}> = ({x, y, t, n = 16, r0 = 260, r1 = 620, color = WHITE, len = 0.45, w = 10}) => {
  if (t < 0 || t > len) return null;
  const u = t / len, a = outExpo(u), tail = outExpo(clamp((u - 0.12) / 0.88));
  return (
    <svg width={W} height={H} style={{position: 'absolute', inset: 0}}>
      {Array.from({length: n}, (_, i) => {
        const g = (i / n) * Math.PI * 2 + 0.2, q = 0.82 + ((i * 37) % 10) / 28;
        const p0 = r0 + (r1 * q - r0) * tail, p1 = r0 + (r1 * q - r0) * a;
        return <line key={i} x1={x + Math.cos(g) * p0} y1={y + Math.sin(g) * p0} x2={x + Math.cos(g) * p1} y2={y + Math.sin(g) * p1} stroke={color} strokeWidth={w * (1 - u * 0.6)} strokeLinecap="round" />;
      })}
    </svg>
  );
};

type Layer = {file: string; turn?: number; breath?: number; alpha?: [number, number]; scale?: [number, number]};
export type RingArt = {id: string; name: string; colors: string[]; layers: Layer[]};

/**
 * The bubble as the app draws it: the ring's own layers, each turning at its own
 * speed, over the theme's disc with the player's icon in it. `d` is the badge's
 * diameter; the ring art reaches 1.48 times that.
 */
export const Bubble: React.FC<{ring?: RingArt; icon: string; theme?: string; x: number; y: number; d: number; t: number; s?: number; rot?: number; o?: number; under?: React.ReactNode; over?: React.ReactNode; dim?: number; spin?: number; shadow?: boolean; span?: number}> = ({ring, icon, theme, x, y, d, t, s = 1, rot = 0, o = 1, under, over, spin = 0, shadow = true, span = 1.48}) => {
  const side = d * span, band = d * 0.12, ms = t * 1000;
  return (
    <div style={{position: 'absolute', left: x - side / 2, top: y - side / 2, width: side, height: side, transform: `scale(${s}) rotate(${rot}deg)`, opacity: o}}>
      {shadow && <div style={{position: 'absolute', left: '50%', top: '50%', width: d * 1.3, height: d * 1.3, marginLeft: -d * 0.65, marginTop: -d * 0.6, borderRadius: '50%', background: `radial-gradient(closest-side, rgba(3,6,30,0.55), rgba(3,6,30,0.4) 72%, rgba(3,6,30,0))`}} />}
      {under}
      <div style={{position: 'absolute', left: (side - d) / 2 + band * 0.6, top: (side - d) / 2 + band * 0.6, width: d - band * 1.2, height: d - band * 1.2, borderRadius: '50%', overflow: 'hidden', background: '#0B1440'}}>
        {theme && <Img src={staticFile(theme)} style={{position: 'absolute', inset: 0, width: '100%', height: '100%'}} />}
        <Img src={staticFile(icon)} style={{position: 'absolute', inset: '-10%', width: '120%', height: '120%'}} />
      </div>
      {ring?.layers.map((l, i) => {
        const turn = l.turn ? (360 * ms) / l.turn : 0;
        const br = l.breath ? 0.75 + 0.25 * Math.sin((ms / l.breath) * Math.PI) : 1;
        const wave = 0.5 + 0.5 * Math.sin((ms / 800) * Math.PI);
        const a = l.alpha ? lerp(l.alpha[0], l.alpha[1], wave) : br, z = l.scale ? lerp(l.scale[0], l.scale[1], wave) : 1;
        return <Img key={i} src={staticFile(l.file)} style={{position: 'absolute', inset: 0, width: '100%', height: '100%', opacity: a, transform: `rotate(${turn + (l.turn ? Math.sign(l.turn) * spin : 0)}deg) scale(${z})`}} />;
      })}
      {over}
    </div>
  );
};

/** The app's win effects, drawn as the app draws them: 40 pieces thrown up that fall and fade. */
const FX: Record<string, {c: string[]; d: (z: number) => string}> = {
  confetti: {c: ['#FFD23F', '#4ADE80', '#FFF3B0', '#3CAAFF', '#FF5C8A'], d: (z) => `M${-z * 0.42} ${-z * 0.7}h${z * 0.84}v${z * 1.4}h${-z * 0.84}z`},
  gems: {c: ['#C04DFF', '#4DFFE1', '#FF4DD2', '#57E06A', '#7FD4FF'], d: (z) => `M0 ${-z}L${z * 0.86} ${-z * 0.45}L${z * 0.62} ${z * 0.8}L0 ${z}L${-z * 0.62} ${z * 0.8}L${-z * 0.86} ${-z * 0.45}z`},
  stars: {c: ['#FFD23F', '#FFE98A', '#FFB200', '#FFFFFF'], d: (z) => 'M' + Array.from({length: 10}, (_, i) => { const r = i % 2 ? z * 0.48 : z * 1.06, a = -Math.PI / 2 + (i * Math.PI) / 5; return `${(Math.cos(a) * r).toFixed(1)} ${(Math.sin(a) * r).toFixed(1)}`; }).join('L') + 'z'},
  hearts: {c: ['#FF4F7B', '#FF7BAA', '#FF2D55', '#FFB3CC'], d: (z) => `M0 ${z * 0.95}C${-z * 1.5} ${-z * 0.1} ${-z * 0.75} ${-z * 1.2} 0 ${-z * 0.38}C${z * 0.75} ${-z * 1.2} ${z * 1.5} ${-z * 0.1} 0 ${z * 0.95}z`},
};
export const WinFx: React.FC<{kind: string; x: number; y: number; t: number; R?: number; n?: number; k?: number}> = ({kind, x, y, t, R = 200, n = 46, k = 2.6}) => {
  const life = 1.35;
  if (t < 0 || t > life) return null;
  const f = FX[kind];
  return (
    <svg width={W} height={H} style={{position: 'absolute', inset: 0}}>
      {Array.from({length: n}, (_, i) => {
        const q = (j: number) => { const v = Math.sin(i * 12.9898 + j * 78.233) * 43758.5453; return v - Math.floor(v); };
        const a = (i / n) * Math.PI * 2 + q(1) * 0.3, v = (0.42 + 0.38 * q(2)) * k, ms = t * 1000;
        const drag = (1 - Math.exp(-ms / 620)) * 620;
        const px = x + Math.cos(a) * (R * 0.8 + v * drag), py = y + Math.sin(a) * (R * 0.8 + v * drag) + 0.5 * 0.0011 * k * ms * ms * 0.55;
        const o = t > life * 0.65 ? 1 - (t - life * 0.65) / (life * 0.35) : 1, z = 17 + 15 * q(3);
        return <path key={i} d={f.d(z)} fill={f.c[i % f.c.length]} opacity={o} transform={`translate(${px.toFixed(1)} ${py.toFixed(1)}) rotate(${(q(4) * 360 + t * (q(5) - 0.5) * 900).toFixed(1)}) scale(${(kind === 'confetti' ? Math.cos(t * 9 + i) : 1).toFixed(2)} 1)`} />;
      })}
    </svg>
  );
};

/** Softly lit pill, for a word over a picture. */
export const Tag: React.FC<{text: string; x: number; y: number; k: number; bg?: string; color?: string; size?: number; rot?: number}> = ({text, x, y, k, bg = WHITE, color = NAVY, size = 54, rot = 0}) =>
  k <= 0 ? null : (
    <div style={{position: 'absolute', left: x - 600, width: 1200, top: y, display: 'flex', justifyContent: 'center', transform: `scale(${k}) rotate(${rot}deg)`}}>
      <div style={{background: bg, color, fontFamily: HEAD, fontSize: size, lineHeight: 1, padding: `${size * 0.34}px ${size * 0.56}px ${size * 0.3}px`, borderRadius: size, boxShadow: '0 16px 40px rgba(4,8,36,0.35)', whiteSpace: 'nowrap'}}>{text}</div>
    </div>
  );

export const glow = (c: string, a = 0.6) => `radial-gradient(closest-side, ${alpha(c, a)}, ${alpha(c, a * 0.4)} 55%, ${alpha(c, 0)})`;
