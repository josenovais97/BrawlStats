/**
 * The app's launcher icons (2.0), drawn here and written as every bitmap the
 * app needs: `node icons.mjs`, with `sharp` next to it. `node icons.mjs
 * preview out.png` draws them side by side, `node icons.mjs play out.png` the
 * 512 px square for the Google Play listing.
 *
 * Each icon is two 108 dp layers (background, foreground); launchers show the
 * middle 72 and cut them to their own shape, so nothing that matters sits
 * outside a 66 dp circle. Bitmaps and not vectors on purpose, see
 * res/mipmap-anydpi-v26/ic_launcher.xml.
 */
import { mkdirSync, rmSync, readdirSync } from 'node:fs';
import sharp from 'sharp';

const RES = new URL('../app/src/main/res/', import.meta.url).pathname;
const cx = 55;
const cy = 51.4;
const r = 22.6;

const at = (deg, rr) => [cx + rr * Math.cos((deg * Math.PI) / 180), cy + rr * Math.sin((deg * Math.PI) / 180)];
const n = (v) => v.toFixed(2);
const pt = ([x, y]) => `${n(x)} ${n(y)}`;

/** A round speech bubble with a tail at the bottom left, in one smooth path. */
const BUBBLE = (() => {
  const a = at(100, r);
  const b = at(158, r);
  const tip = at(131.5, r * 1.5);
  // Along the circle where the tail leaves it and comes back, so neither join shows a corner.
  const go = (deg, [x, y], k) => [x + k * Math.sin((deg * Math.PI) / 180), y - k * Math.cos((deg * Math.PI) / 180)];
  return `M ${pt(a)} A ${r} ${r} 0 1 0 ${pt(b)} C ${pt(go(158, b, 6))} ${pt([tip[0] + 2.6, tip[1] - 7.5])} ${pt([tip[0] + 0.3, tip[1] - 2.4])} Q ${pt([tip[0] - 0.5, tip[1] + 0.4])} ${pt([tip[0] + 2.2, tip[1] - 0.1])} C ${pt([tip[0] + 8.6, tip[1] - 1.6])} ${pt(go(100, a, -7))} ${pt(a)} Z`;
})();

const starPoints = (x, y, R, q, points = 5) =>
  Array.from({ length: points * 2 }, (_, i) => {
    const t = ((-90 + (i * 180) / points) * Math.PI) / 180;
    const s = i % 2 ? q : R;
    return `${n(x + s * Math.cos(t))},${n(y + s * Math.sin(t))}`;
  }).join(' ');

/** A four-point glint. */
const glint = (x, y, s, col = '#fff') =>
  `<path d="M${x} ${y - s} Q${x + s * 0.14} ${y - s * 0.14} ${x + s} ${y} Q${x + s * 0.14} ${y + s * 0.14} ${x} ${y + s} Q${x - s * 0.14} ${y + s * 0.14} ${x - s} ${y} Q${x - s * 0.14} ${y - s * 0.14} ${x} ${y - s}Z" fill="${col}"/>`;

const rays = (count, col, op) =>
  Array.from({ length: count }, (_, i) => {
    const a = ((i * 360) / count) * (Math.PI / 180);
    const b = (((i + 0.5) * 360) / count) * (Math.PI / 180);
    const p = (t) => `${n(54 + 110 * Math.cos(t))} ${n(52 + 110 * Math.sin(t))}`;
    return `<path d="M54 52 L${p(a)} L${p(b)}Z" fill="${col}" opacity="${op}"/>`;
  }).join('');

/** Always the same scatter: a small seeded generator. */
function dots(seed, count, col, box = [0, 0, 108, 108], size = [0.25, 0.8]) {
  let s = seed;
  const rnd = () => ((s = (s * 16807) % 2147483647) - 1) / 2147483646;
  return Array.from({ length: count }, () => {
    const [x, y] = [box[0] + rnd() * (box[2] - box[0]), box[1] + rnd() * (box[3] - box[1])];
    return `<circle cx="${n(x)}" cy="${n(y)}" r="${n(size[0] + rnd() * (size[1] - size[0]))}" fill="${col}" opacity="${n(0.35 + rnd() * 0.65)}"/>`;
  }).join('');
}

const stops = (cols) => cols.map((c, i) => `<stop offset="${n(i / (cols.length - 1))}" stop-color="${c}"/>`).join('');
const down = (id, cols) => `<linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1">${stops(cols)}</linearGradient>`;
const across = (id, cols) => `<linearGradient id="${id}" x1="0" y1="0" x2="1" y2="1">${stops(cols)}</linearGradient>`;

/** A cut gem inside the bubble: a ring of facets around a flat table, lit from the top left. */
function gem([dark, mid, light, white]) {
  const N = 10;
  const ring = (q, off) => Array.from({ length: N }, (_, i) => at(-90 + off + (i * 360) / N, q));
  const outer = ring(r * 1.75, 0);
  const inner = ring(r * 0.66, 18);
  const lit = (p, q, s) => {
    const a = Math.atan2((p[1] + q[1] + s[1]) / 3 - cy, (p[0] + q[0] + s[0]) / 3 - cx);
    const k = (Math.cos(a + (Math.PI * 3) / 4) + 1) / 2;
    return k > 0.82 ? white : k > 0.55 ? light : k > 0.25 ? mid : dark;
  };
  let out = '';
  for (let i = 0; i < N; i++) {
    const j = (i + 1) % N;
    const tri = [[outer[i], outer[j], inner[i]], [inner[i], outer[j], inner[j]]];
    tri.forEach((t, k) => {
      const c = lit(...t);
      out += `<polygon points="${t.map(pt).join(' ')}" fill="${c}" stroke="${c}" stroke-width=".3" opacity="${k ? 0.82 : 1}"/>`;
    });
  }
  return `<rect width="108" height="108" fill="${mid}"/>${out}<polygon points="${inner.map(pt).join(' ')}" fill="url(#table)"/>`;
}

/** The bubble itself: thick outline, a lip along the bottom edge, the fill, and a shine on top. */
function bubble({ ink, rim, lip, fill, shine = 0.8, glyph, over = '' }) {
  return `<g filter="url(#drop)"><path d="${BUBBLE}" fill="${ink}" stroke="${ink}" stroke-width="7.6" stroke-linejoin="round"/></g>
    ${rim ? `<path d="${BUBBLE}" fill="none" stroke="${rim}" stroke-width="4.4" stroke-linejoin="round"/>` : ''}
    <clipPath id="in"><path d="${BUBBLE}"/></clipPath>
    <path d="${BUBBLE}" fill="${lip}"/>
    <g clip-path="url(#in)"><g clip-path="url(#up)">${fill}</g>
    <ellipse cx="${cx}" cy="${n(cy - r * 0.6)}" rx="${n(r * 0.8)}" ry="${n(r * 0.36)}" fill="url(#shine)" opacity="${shine}"/></g>
    ${glyph}${over}`;
}

const star = (ink, { edge, size = 13.4 } = {}) =>
  `${edge ? `<polygon points="${starPoints(cx, cy + 0.9, size, size * 0.52)}" fill="${edge}" stroke="${edge}" stroke-width="7.4" stroke-linejoin="round"/>` : ''}<polygon points="${starPoints(cx, cy + 0.6, size, size * 0.52)}" fill="${ink}" stroke="${ink}" stroke-width="3.2" stroke-linejoin="round"/>`;
const three = (ink) => [-9.6, 0, 9.6].map((d) => `<circle cx="${cx + d}" cy="${cy}" r="3.6" fill="${ink}"/>`).join('');
const full = (id) => `<rect width="108" height="108" fill="url(#${id})"/>`;

const CROWN = `<g transform="rotate(13 ${cx + 6} ${cy - 24}) translate(${cx + 6} ${cy - 25.5}) scale(1.08)">
  <path d="M-10.5 6 L-12.2 -5.4 L-5.6 -0.8 L0 -9 L5.6 -0.8 L12.2 -5.4 L10.5 6 Z" fill="#1b1203" stroke="#1b1203" stroke-width="6" stroke-linejoin="round"/>
  <path d="M-10.5 6 L-12.2 -5.4 L-5.6 -0.8 L0 -9 L5.6 -0.8 L12.2 -5.4 L10.5 6 Z" fill="url(#crown)" stroke="#FFD95A" stroke-width="1.2" stroke-linejoin="round"/>
  <rect x="-10.6" y="3.2" width="21.2" height="3.6" rx="1" fill="#F08A00"/><circle cx="0" cy="5" r="1.5" fill="#ff3b5c"/></g>`;

const GOLD = ['#FFEC94', '#FFC72E', '#FF9A08'];

export const ICONS = {
  // The one everybody has: the gold bubble on the app's blue.
  '': {
    defs: down('fill', GOLD),
    bg: ['#4d88ff', '#2448cc', '#0c185a'],
    back: rays(14, '#fff', 0.075),
    front: bubble({ ink: '#0b1440', lip: '#E27C00', fill: full('fill'), glyph: star('#0b1440') }),
  },
  // The look the app had before, for those who liked it.
  _midnight: {
    defs: down('fill', GOLD),
    bg: ['#26336b', '#111a3f', '#070b1e'],
    back: dots(11, 46, '#cfe0ff'),
    front: bubble({ ink: '#05081a', lip: '#E27C00', fill: full('fill'), glyph: three('#05081a') }),
  },
  _supporter: {
    defs: down('fill', ['#FFF4B8', '#FFCB3A', '#F28B00']) + down('crown', ['#FFF1A8', '#FFB81C']),
    bg: ['#8a5a08', '#3d2503', '#140b01'],
    back: rays(14, '#FFCB3A', 0.2),
    front: bubble({ ink: '#1b1203', rim: '#FFE9A0', lip: '#C96A00', fill: full('fill'), glyph: star('#fff', { edge: '#1b1203', size: 11.6 }), over: CROWN + glint(29, 42, 4.2) + glint(79, 66, 3.6) }).replace(/^/, '<g transform="translate(54 71) scale(.86) translate(-54 -71)">') + '</g>',
  },
  _obsidian: {
    defs: down('table', ['#4a4358', '#1d1926']) + down('gold', GOLD),
    bg: ['#4a4358', '#221d2c', '#0c0a11'],
    back: rays(14, '#fff', 0.035),
    front: bubble({ ink: '#0a080f', rim: 'url(#gold)', lip: '#0f0c15', fill: gem(['#17131f', '#2b2536', '#453d56', '#6f6587']), shine: 0.22, glyph: star('url(#gold)') }),
  },
  _holo: {
    defs: across('fill', ['#ffb3e6', '#c7a8ff', '#8fe3ff', '#b8ffd9']),
    bg: ['#7a4be0', '#3b2191', '#170b45'],
    back: rays(14, '#8fe3ff', 0.1),
    front: bubble({ ink: '#1a0f42', rim: '#fff', lip: '#8f7be6', fill: full('fill'), shine: 0.9, glyph: star('#2a1a66'), over: glint(74.5, 34, 5) + glint(29, 60, 3.2) }),
  },
  _galaxy: {
    defs: `<radialGradient id="fill" cx=".38" cy=".3" r=".85">${stops(['#ff9ae8', '#a64dff', '#4a22c9', '#1a0b5c'])}</radialGradient>`,
    bg: ['#4b2ac2', '#1f1069', '#08041f'],
    back: dots(7, 70, '#e6d4ff', [0, 0, 108, 108], [0.25, 0.9]),
    front: bubble({ ink: '#0d0530', rim: '#d58cff', lip: '#1a0b5c', fill: full('fill') + dots(29, 34, '#fff', [30, 28, 80, 76], [0.3, 0.9]), shine: 0.4, glyph: star('#fff', { edge: '#2a1080', size: 11.6 }), over: glint(74.5, 34, 5) }),
  },
  _ruby: {
    defs: down('table', ['#ff6b88', '#c3122f']),
    bg: ['#c21f46', '#620a22', '#22030c'],
    back: rays(14, '#ff8aa2', 0.09),
    front: bubble({ ink: '#24030d', rim: '#ffb3c2', lip: '#7a0a22', fill: gem(['#8f0f2a', '#d31f43', '#ff5c7a', '#ffb3c2']), shine: 0.35, glyph: star('#fff', { edge: '#4d0618', size: 11.6 }), over: glint(74.5, 34, 5) }),
  },
  _emerald: {
    defs: down('table', ['#63f0a0', '#0e9a4c']),
    bg: ['#159a55', '#074d2a', '#02190e'],
    back: rays(14, '#a6ffc9', 0.09),
    front: bubble({ ink: '#021a0e', rim: '#c8ffdd', lip: '#0a5e30', fill: gem(['#0c6e39', '#1fb863', '#4be08a', '#c2ffd9']), shine: 0.35, glyph: star('#fff', { edge: '#04331b', size: 11.6 }), over: glint(74.5, 34, 5) }),
  },
  _diamond: {
    defs: down('table', ['#d6f9ff', '#4cc4f2']),
    bg: ['#2f9fe0', '#0d4c8f', '#031a38'],
    back: rays(14, '#d6f9ff', 0.1),
    front: bubble({ ink: '#04203f', rim: '#ffffff', lip: '#1a7db8', fill: gem(['#2b9bd6', '#63cdf5', '#a6ecff', '#ffffff']), shine: 0.5, glyph: star('#07315c'), over: glint(74.5, 34, 5) + glint(29, 60, 3.2) }),
  },
};

const shared = (i) => `<defs>${i.defs}
  <radialGradient id="bg" gradientUnits="userSpaceOnUse" cx="54" cy="46" r="62">${stops(i.bg)}</radialGradient>
  <linearGradient id="shine" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
  <clipPath id="up"><path d="${BUBBLE}" transform="translate(0 -2.5)"/></clipPath>
  <filter id="drop" x="-30%" y="-30%" width="160%" height="170%"><feDropShadow dx="0" dy="2.2" stdDeviation="1.6" flood-color="#000" flood-opacity=".45"/></filter></defs>`;
const svg = (body, box = '0 0 108 108') => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="${box}" width="1080" height="1080">${body}</svg>`);

export const layers = (i) => ({
  background: svg(`${shared(i)}<rect width="108" height="108" fill="url(#bg)"/>${i.back}`),
  foreground: svg(`${shared(i)}${i.front}`),
  /** What a launcher shows, before its own cut. */
  whole: (box = '18 18 72 72') => svg(`${shared(i)}<rect width="108" height="108" fill="url(#bg)"/>${i.back}${i.front}`, box),
});

/** Android 13's themed icons: one flat shape the phone colours itself, the star cut out of the bubble. */
const MONO = svg(`<mask id="m"><rect width="108" height="108" fill="#fff"/><polygon points="${starPoints(cx, cy + 0.6, 13.4, 7)}" fill="#000" stroke="#000" stroke-width="3.2" stroke-linejoin="round"/></mask><path d="${BUBBLE}" fill="#fff" stroke="#fff" stroke-width="3" stroke-linejoin="round" mask="url(#m)"/>`);

const DENSITY = { mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4 };
const cut = async (buffer, size, radius) =>
  sharp(await sharp(buffer).resize(size, size).png().toBuffer())
    .composite([{ input: Buffer.from(`<svg width="${size}" height="${size}"><rect width="${size}" height="${size}" rx="${radius}"/></svg>`), blend: 'dest-in' }])
    .png()
    .toBuffer();

async function write() {
  for (const [d, k] of Object.entries(DENSITY)) {
    const dir = `${RES}mipmap-${d}/`;
    mkdirSync(dir, { recursive: true });
    for (const f of readdirSync(dir)) if (f.startsWith('ic_launcher')) rmSync(dir + f);
    const webp = { quality: 92, alphaQuality: 100, effort: 6 };
    for (const [id, icon] of Object.entries(ICONS)) {
      const l = layers(icon);
      for (const part of ['background', 'foreground']) {
        await sharp(l[part]).resize(Math.round(108 * k)).webp(webp).toFile(`${dir}ic_launcher${id}_${part}.webp`);
      }
    }
    await sharp(MONO).resize(Math.round(108 * k)).webp({ lossless: true }).toFile(`${dir}ic_launcher_monochrome.webp`);
    const whole = layers(ICONS['']).whole();
    const size = Math.round(48 * k);
    await sharp(await cut(whole, size, size * 0.22)).webp(webp).toFile(`${dir}ic_launcher.webp`);
    await sharp(await cut(whole, size, size / 2)).webp(webp).toFile(`${dir}ic_launcher_round.webp`);
  }
}

async function preview(out) {
  const comp = [];
  let i = 0;
  for (const icon of Object.values(ICONS)) {
    const whole = layers(icon).whole();
    for (const [j, [size, radius]] of [[200, 48], [200, 100], [72, 36]].entries()) {
      comp.push({ input: await cut(whole, size, radius), left: 14 + i * 214, top: [14, 226, 438][j] });
    }
    i++;
  }
  await sharp({ create: { width: i * 214 + 14, height: 524, channels: 3, background: '#c9d2e3' } }).composite(comp).png().toFile(out);
}

const [what, out] = process.argv.slice(2);
if (what === 'preview') await preview(out);
else if (what === 'play') await sharp(layers(ICONS['']).whole()).resize(512, 512).flatten().png().toFile(out);
else await write();
