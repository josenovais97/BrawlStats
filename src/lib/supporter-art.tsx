/**
 * The gold look of a Bubble Supporter's share images (2026-12-02, owner:
 * "make it nice"): a gold frame round the whole picture, stars in its
 * corners and a "Bubble Supporter" ribbon under the name. Used by the app's
 * cards (/api/bubble/card) and the profile's story card, for tags in
 * bubble_supporters (lib/bubble-supporter). Satori markup: every element is
 * a flex box and the frame is two layers, since Satori has no gradient border.
 */

/** The frame's width. */
export const FRAME = 22;

/** The image's own background on a supporter's card: the gold that shows round the edge. */
export const GOLD_FRAME_BG =
  'linear-gradient(135deg, #fff1b3, #ffc53d 22%, #c9760a 48%, #ffc53d 70%, #fff4c2 85%, #e8930c)';

/** A four-point star. */
export function Star({ size, color }: { size: number; color: string }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24">
      <path fill={color} d="M12 0c.6 6.2 5.8 11.4 12 12-6.2.6-11.4 5.8-12 12-.6-6.2-5.8-11.4-12-12C6.2 11.4 11.4 6.2 12 0Z" />
    </svg>
  );
}

/** Where the inner panel sits, for layers that should stay inside the frame. */
export function innerBox(width: number, height: number) {
  return { top: FRAME, left: FRAME, width: width - FRAME * 2, height: height - FRAME * 2, borderRadius: 54 };
}

/**
 * The panel inside the frame, in the card's own background colour. First
 * child of the image's root, so everything after it draws on top.
 */
export function GoldPanel({ width, height, background }: { width: number; height: number; background: string }) {
  return (
    <div
      style={{
        position: 'absolute',
        ...innerBox(width, height),
        background,
        boxShadow: 'inset 0 0 0 4px rgba(122,70,0,0.55)',
      }}
    />
  );
}

/** Stars just inside the frame's four corners. Spread into the root's children. */
export function cornerStars(width: number, height: number) {
  const stars = [
    { x: 52, y: 52, size: 54 },
    { x: 128, y: 40, size: 26 },
    { x: width - 106, y: 52, size: 54 },
    { x: width - 150, y: 44, size: 24 },
    { x: 50, y: height - 110, size: 46 },
    { x: width - 100, y: height - 110, size: 46 },
  ];
  return stars.map((c) => (
    <div key={`${c.x}-${c.y}`} style={{ position: 'absolute', display: 'flex', top: c.y, left: c.x }}>
      <Star size={c.size} color="#ffd76a" />
    </div>
  ));
}

/** The gold pill under the player's name. */
export function SupporterRibbon({ label, fontFamily, size = 34 }: { label: string; fontFamily: string; size?: number }) {
  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        alignSelf: 'flex-start',
        gap: Math.round(size * 0.35),
        padding: `${Math.round(size * 0.24)}px ${Math.round(size * 0.82)}px ${Math.round(size * 0.3)}px ${Math.round(size * 0.6)}px`,
        borderRadius: 999,
        background: 'linear-gradient(180deg, #fff1b3, #ffc53d 55%, #e8930c)',
        boxShadow: '0 5px 0 #7a4600',
        color: '#3a2300',
        fontFamily,
        fontSize: size,
        letterSpacing: 1,
      }}
    >
      <Star size={size} color="#3a2300" />
      {label}
    </div>
  );
}
