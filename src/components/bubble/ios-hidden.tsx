'use client';

import { useEffect, useState, type ReactNode } from 'react';

/**
 * Its children everywhere except on an iPhone or iPad, which cannot install
 * an Android app. Rendered on the server for everyone, so Android and desktop
 * readers (Google Play installs to a phone from a desktop browser) never see
 * the card arrive late; only iOS loses it, after hydration.
 */
export function IosHidden({ children }: { children: ReactNode }) {
  const [ios, setIos] = useState(false);
  useEffect(() => {
    const ua = navigator.userAgent;
    // iPadOS reports a Mac; a touch screen tells them apart.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    setIos(/iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1));
  }, []);
  return ios ? null : <>{children}</>;
}
