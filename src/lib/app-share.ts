/**
 * Sharing and copying that also work inside the Bubble app (2026-12-14,
 * owner: "daily challenge is still buggy").
 *
 * The app shows the daily challenge and the giveaway in an Android WebView,
 * which has no `navigator.share` and whose clipboard API refuses without a
 * prompt -- so Share did nothing there and Copy failed silently. From 1.53 the
 * app's bridge (WebTabs `BrawlZoneTab.share`) opens the phone's share sheet;
 * an older app still gets the copy, through the old `execCommand` path the
 * WebView does allow.
 */

type Bridge = { share?: (text: string) => void };

/** The app's share sheet, when the page runs inside an app that has one. */
export function appShare(text: string): boolean {
  if (typeof window === 'undefined') return false;
  const bridge = (window as { BrawlZoneTab?: Bridge }).BrawlZoneTab;
  if (typeof bridge?.share !== 'function') return false;
  bridge.share(text);
  return true;
}

/** Copies [text]: the clipboard API first, then a hidden text field. */
export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    /* Refused (a WebView): the old way below. */
  }
  try {
    const field = document.createElement('textarea');
    field.value = text;
    field.setAttribute('readonly', '');
    field.style.position = 'fixed';
    field.style.opacity = '0';
    document.body.appendChild(field);
    field.select();
    const done = document.execCommand('copy');
    field.remove();
    return done;
  } catch {
    return false;
  }
}
