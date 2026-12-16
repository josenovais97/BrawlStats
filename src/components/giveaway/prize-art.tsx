import type { Prize } from '@/lib/giveaway';

/**
 * The giveaway's skins side by side (2026-12-10, when Tabby Kit joined Whale
 * Watch Nita): the one drawn next first, on the home tile and the banner.
 * The height comes from `className`; each keeps its own shape. The Starr Drop
 * (2026-12-16) stands small at the skins' feet, so three fit on a phone.
 */
export function PrizeArt({ prizes, className }: { prizes: Prize[]; className: string }) {
  return (
    <span className="flex items-end justify-center">
      {prizes.map((p, i) => (
        // eslint-disable-next-line @next/next/no-img-element -- a small pre-compressed Fan Kit picture
        <img key={p.name} src={p.art} alt={p.name} width={p.width} height={p.height} className={`reward-float block w-auto ${i ? (p.skin ? '-ml-5' : 'relative z-20 -ml-6') : 'relative z-10'} ${className}`} style={p.skin ? undefined : { height: '3.25rem' }} />
      ))}
    </span>
  );
}
