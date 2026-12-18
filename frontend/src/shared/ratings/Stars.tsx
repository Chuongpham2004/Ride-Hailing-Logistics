/** Read-only stars, e.g. "★★★★☆ 4,2" — the number carries the meaning, the stars are decoration. */
export function Stars({ value, className = '' }: { value: number; className?: string }) {
  const full = Math.round(value);
  return (
    <span className={`inline-flex items-center gap-1 ${className}`}>
      <span aria-hidden="true" className="tracking-[2px] text-sign">
        {'★'.repeat(full)}
        <span className="text-field">{'★'.repeat(5 - full)}</span>
      </span>
      <span className="font-semibold">{value.toLocaleString('vi-VN', { maximumFractionDigits: 1 })}</span>
    </span>
  );
}
