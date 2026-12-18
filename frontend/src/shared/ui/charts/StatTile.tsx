import type { ReactNode } from 'react';

/** One headline number with its label and an optional note under it. */
export function StatTile({ label, value, note }: { label: string; value: ReactNode; note?: ReactNode }) {
  return (
    <div className="flex min-w-0 flex-col gap-0.5 rounded-xl border border-line bg-white px-4 py-3">
      <span className="text-sm text-curb">{label}</span>
      <strong className="text-[26px] leading-tight font-bold tabular-nums">{value}</strong>
      {note && <span className="text-sm text-ink-2">{note}</span>}
    </div>
  );
}
