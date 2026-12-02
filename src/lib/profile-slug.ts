/**
 * The short profile link's name (2026-12-02, owner): brawlzone.net/u/woody,
 * made from the in-game name so there is nothing to type and nothing to
 * moderate. Accents are dropped and Cyrillic is spelled in Latin letters; a
 * name with fewer than three usable letters (all emoji, Chinese, Arabic) uses
 * the player tag instead. A taken name gets a number: woody, woody2, ...
 */

const LETTERS: Record<string, string> = {
  а: 'a', б: 'b', в: 'v', г: 'g', д: 'd', е: 'e', ё: 'e', ж: 'zh', з: 'z', и: 'i', й: 'y', к: 'k', л: 'l',
  м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'h', ц: 'ts', ч: 'ch', ш: 'sh',
  щ: 'sch', ъ: '', ы: 'y', ь: '', э: 'e', ю: 'yu', я: 'ya', і: 'i', ї: 'yi', є: 'ye', ґ: 'g',
  ı: 'i', ß: 'ss', ø: 'o', æ: 'ae', œ: 'oe', đ: 'd', ł: 'l', þ: 'th', ð: 'd',
};

export const SLUG_MAX = 20;

/** The name part of a slug, before any number is added. */
export function slugBase(name: string, tag: string): string {
  // Letters first: NFKD would split й into и and a mark, and the mark goes.
  const plain = [...name.toLowerCase()]
    .map((c) => LETTERS[c] ?? c)
    .join('')
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^a-z0-9]+/g, '')
    .slice(0, SLUG_MAX);
  return plain.length >= 3 ? plain : tag.replace(/^#/, '').toLowerCase();
}

/** The nth choice for a name: the base, then base2, base3, ... */
export function slugCandidate(base: string, n: number): string {
  return n <= 1 ? base : `${base}${n}`;
}

/** Whether a path segment can be a slug at all, before asking the database. */
export function isSlug(value: string): boolean {
  return /^[a-z0-9]{3,24}$/.test(value);
}
