/**
 * Names the picture renderer can draw (2026-12-11).
 *
 * Satori has no right-to-left text: Hebrew comes out with its letters in
 * reverse order, and most Arabic words throw ("lookupType: 5 - substFormat: 3
 * is not yet supported"), which turned every share card of the Arabic app into
 * an error 500. So pictures use the English game names for those app languages,
 * and a player's name written in such a script gives way to what is passed in,
 * normally the tag.
 */

const RTL_LETTERS = /[\p{Script=Arabic}\p{Script=Hebrew}\p{Script=Syriac}\p{Script=Thaana}\p{Script=Nko}]+/gu;

/** True for app languages written right to left. */
export function isRtlLang(code: string | null | undefined): boolean {
  return /^(ar|he|iw|fa|ur)(?:$|[-_])/i.test(code ?? '');
}

/** `text` when it can be drawn, what is left of it without right-to-left letters, or `fallback`. */
export function drawableName(text: string, fallback: string): string {
  if (text.search(RTL_LETTERS) < 0) return text;
  const left = text.replace(RTL_LETTERS, '').replace(/\s+/g, ' ').trim();
  return (left.match(/[\p{L}\p{N}]/gu)?.length ?? 0) >= 2 ? left : fallback;
}
