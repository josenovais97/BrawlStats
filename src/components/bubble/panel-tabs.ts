/**
 * Which panel tabs show, and in what order (2026-12-14, owner: "let users
 * customize the panel itself? for instance i only use the meta tab").
 *
 * Kept in the panel's own storage as a list of tab keys. With one tab left
 * the tab bar goes away and the panel opens straight on it. Pure, so the
 * rules are tested without a browser.
 */
export type Tab = 'meta' | 'comps' | 'draft' | 'counters' | 'builds' | 'trophies';

export const ALL_TABS: readonly Tab[] = ['meta', 'comps', 'draft', 'counters', 'builds', 'trophies'];
export const STORED_TABS = 'brawlzone.bubble.tabs';

export function isTab(x: unknown): x is Tab {
  return typeof x === 'string' && (ALL_TABS as readonly string[]).includes(x);
}

/** The stored list, cleaned: known tabs once each, and never none (then all). */
export function readShown(raw: string | null): Tab[] {
  try {
    const list: unknown = JSON.parse(raw ?? '');
    if (Array.isArray(list)) {
      const shown = [...new Set(list.filter(isTab))];
      if (shown.length > 0) return shown;
    }
  } catch {
    // Nothing stored, or something else stored there: all tabs.
  }
  return [...ALL_TABS];
}

/** Shows or hides one tab. The last one left stays; a tab shown again goes last. */
export function toggleTab(shown: readonly Tab[], tab: Tab): Tab[] {
  if (shown.includes(tab)) return shown.length > 1 ? shown.filter((t) => t !== tab) : [...shown];
  return [...shown, tab];
}

/** Moves a shown tab one place up (-1) or down (1). */
export function moveTab(shown: readonly Tab[], tab: Tab, by: -1 | 1): Tab[] {
  const list = [...shown];
  const at = list.indexOf(tab);
  const to = at + by;
  if (at < 0 || to < 0 || to >= list.length) return list;
  [list[at], list[to]] = [list[to], list[at]];
  return list;
}

/** Every tab in the editor's order: the shown ones as set, then the hidden ones. */
export function editorOrder(shown: readonly Tab[]): Tab[] {
  return [...shown, ...ALL_TABS.filter((t) => !shown.includes(t))];
}
