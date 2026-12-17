import type { Metadata } from 'next';

import { StreamOverlay } from '@/components/bubble/stream-overlay';

/**
 * The stream overlay (Bubble, 2026-12-17): a browser source for OBS, its
 * link given by the app. One static page; the player rides in the query and
 * is read in the browser. Not linked from the site and not indexed.
 */

export const metadata: Metadata = {
  title: 'BrawlZone stream overlay',
  robots: { index: false, follow: false },
  alternates: { canonical: '/bubble/overlay' },
};

export default function OverlayPage() {
  return (
    <>
      {/* Nothing but the card, on a see-through page (OBS keeps transparency). */}
      <style>{`
        html, body { background: transparent !important; }
        body * { visibility: hidden !important; }
        [data-overlay], [data-overlay] * { visibility: visible !important; }
        [data-overlay] { position: fixed !important; left: 0; top: 0; z-index: 2147483647; }
      `}</style>
      <StreamOverlay />
    </>
  );
}
