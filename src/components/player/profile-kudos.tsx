'use client';

import { useEffect, useState } from 'react';

/**
 * Kudos on a Bubble Supporter's profile (2026-12-02, owner): 🔥 👑 💪 with
 * their counts. One tap a day per visitor; the server keeps the count
 * (lib/profile-kudos) and this remembers the day so the buttons show it.
 * Its two words come from the server's dictionary (PlayerHeader).
 */

type Kind = 'fire' | 'crown' | 'muscle';
type Totals = Record<Kind, number>;

const KINDS: { kind: Kind; emoji: string }[] = [
  { kind: 'fire', emoji: '🔥' },
  { kind: 'crown', emoji: '👑' },
  { kind: 'muscle', emoji: '💪' },
];

const today = () => new Date().toISOString().slice(0, 10);

export function ProfileKudos({
  tag,
  initial,
  labels,
}: {
  tag: string;
  initial: Totals;
  labels: { give: string; thanks: string };
}) {
  const [totals, setTotals] = useState(initial);
  const [given, setGiven] = useState<Kind | null>(null);
  const key = `bz-kudos-${tag}`;

  useEffect(() => {
    const raw = window.localStorage.getItem(key);
    const [day, kind] = raw?.split('|') ?? [];
    // eslint-disable-next-line react-hooks/set-state-in-effect -- localStorage is only readable after mount
    if (day === today() && (kind === 'fire' || kind === 'crown' || kind === 'muscle')) setGiven(kind);
  }, [key]);

  async function give(kind: Kind) {
    if (given) return;
    setGiven(kind);
    setTotals((now) => ({ ...now, [kind]: now[kind] + 1 }));
    window.localStorage.setItem(key, `${today()}|${kind}`);
    const res = await fetch('/api/kudos', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ tag, kind }),
    }).catch(() => null);
    const body = (await res?.json().catch(() => null)) as { totals?: Totals | null } | null;
    if (body?.totals) setTotals((now) => ({ ...body.totals!, [kind]: Math.max(body.totals![kind], now[kind]) }));
  }

  return (
    <div className="flex flex-wrap items-center gap-1.5">
      <span className="text-[11px] font-bold text-[var(--bz-hi)] sm:text-xs">{given ? labels.thanks : labels.give}</span>
      {KINDS.map(({ kind, emoji }) => (
        <button
          key={kind}
          type="button"
          onClick={() => void give(kind)}
          disabled={given != null}
          aria-pressed={given === kind}
          className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs font-bold tabular-nums transition ${
            given === kind
              ? 'border-[var(--bz-a)] bg-[var(--bz-a)]/25 text-white'
              : 'border-[var(--bz-a)]/35 text-[var(--bz-hi)] enabled:hover:border-[var(--bz-a)] enabled:active:scale-95 disabled:opacity-70'
          }`}
        >
          <span aria-hidden>{emoji}</span>
          {totals[kind]}
        </button>
      ))}
    </div>
  );
}
