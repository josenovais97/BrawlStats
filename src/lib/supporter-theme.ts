/**
 * Bubble Supporter profile themes (2026-12-02, owner): the colour of the gold
 * profile, picked in the app. Gold is the default and what null means. Each
 * is a light, main, mid and dark shade, the badge's text colour and its ledge;
 * the profile header reads them as CSS variables (globals.css, .bz-theme-*)
 * and the share cards from here (lib/supporter-art).
 *
 * The app keeps the same keys (Supporter.THEMES).
 */
export const SUPPORTER_THEMES = {
  gold: { hi: '#fff4c2', a: '#ffc53d', mid: '#e8930c', lo: '#c9760a', ink: '#3a2300', ledge: '#7a4600' },
  diamond: { hi: '#eafcff', a: '#7fdcff', mid: '#3fb0f0', lo: '#1f78c8', ink: '#05253d', ledge: '#0d4f86' },
  ruby: { hi: '#ffe0e6', a: '#ff5c7a', mid: '#e0234a', lo: '#a3122f', ink: '#3d0011', ledge: '#6e0a20' },
  emerald: { hi: '#dcffea', a: '#41e08a', mid: '#18b866', lo: '#0d8048', ink: '#00301a', ledge: '#0a5a33' },
  galaxy: { hi: '#f3e8ff', a: '#b98cff', mid: '#8b5cf6', lo: '#5b2fd6', ink: '#1e0b45', ledge: '#3b1c8f' },
} as const;

export type SupporterTheme = keyof typeof SUPPORTER_THEMES;
export type ThemeColors = (typeof SUPPORTER_THEMES)[SupporterTheme];

export function isSupporterTheme(value: unknown): value is SupporterTheme {
  return typeof value === 'string' && Object.hasOwn(SUPPORTER_THEMES, value);
}

/** "#ffc53d" at an opacity, as rgba(), which every renderer reads. */
export function alpha(hex: string, opacity: number): string {
  const n = Number.parseInt(hex.slice(1), 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${opacity})`;
}

export function themeColors(theme: SupporterTheme | null | undefined): ThemeColors {
  return SUPPORTER_THEMES[theme ?? 'gold'];
}
