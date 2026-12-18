import { useEffect, useId, useRef, useState } from 'react';

export interface BarSeries {
  name: string;
  color: string;
}

export interface BarDatum {
  key: string;
  /** Under the column, e.g. "18/12". */
  label: string;
  /** Long form for the tooltip and the table, e.g. "Thứ Sáu 18/12". */
  title?: string;
  /** One value per series, stacked bottom to top in series order. */
  values: number[];
}

const HEIGHT = 200;
const AXIS_LEFT = 56;
const AXIS_BOTTOM = 24;
const TOP = 8;
const MAX_BAR = 24;
const RADIUS = 4;
const GAP = 2;

/** A round step (1, 2 or 5 × 10ⁿ) giving about four grid lines up to `max`. */
function niceStep(max: number): number {
  if (max <= 0) return 1;
  const raw = max / 4;
  const power = 10 ** Math.floor(Math.log10(raw));
  const unit = raw / power;
  return (unit <= 1 ? 1 : unit <= 2 ? 2 : unit <= 5 ? 5 : 10) * power;
}

/** A column segment: 4 px rounded at the data end, square at the baseline. */
function segmentPath(x: number, y: number, width: number, height: number, rounded: boolean): string {
  const r = rounded ? Math.min(RADIUS, height, width / 2) : 0;
  return `M${x},${y + height}V${y + r}Q${x},${y} ${x + r},${y}H${x + width - r}Q${x + width},${y} ${x + width},${y + r}V${y + height}Z`;
}

function useWidth<T extends HTMLElement>() {
  const ref = useRef<T>(null);
  const [width, setWidth] = useState(640);
  useEffect(() => {
    const element = ref.current;
    if (!element || typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(([entry]) => {
      if (entry && entry.contentRect.width > 0) setWidth(entry.contentRect.width);
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, []);
  return [ref, width] as const;
}

/**
 * Columns from one baseline, stacked when there are several series. Hovering or focusing a
 * column shows its values; the table view carries the same numbers for screen readers and for
 * anyone who cannot tell the colours apart.
 */
export function BarChart({
  title,
  data,
  series,
  format,
  axisFormat = format,
}: {
  title: string;
  data: BarDatum[];
  series: BarSeries[];
  format: (value: number) => string;
  axisFormat?: (value: number) => string;
}) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const [active, setActive] = useState<number | null>(null);
  const [asTable, setAsTable] = useState(false);
  const titleId = useId();

  const totals = data.map((d) => d.values.reduce((sum, v) => sum + v, 0));
  const step = niceStep(Math.max(0, ...totals));
  const top = Math.max(step, Math.ceil(Math.max(0, ...totals) / step) * step);
  const ticks = Array.from({ length: Math.round(top / step) + 1 }, (_, i) => i * step);

  const plotWidth = Math.max(0, width - AXIS_LEFT);
  const plotHeight = HEIGHT - TOP - AXIS_BOTTOM;
  const slot = data.length ? plotWidth / data.length : plotWidth;
  const bar = Math.max(2, Math.min(MAX_BAR, slot * 0.6));
  const labelEvery = Math.max(1, Math.ceil(data.length / Math.max(1, Math.floor(plotWidth / 44))));
  const y = (value: number) => TOP + plotHeight - (value / top) * plotHeight;

  const legend = series.length > 1 && (
    <ul className="m-0 flex list-none flex-wrap gap-4 p-0 text-sm text-ink-2">
      {series.map((s) => (
        <li key={s.name} className="flex items-center gap-1.5">
          <span aria-hidden="true" className="size-3 rounded-[3px]" style={{ background: s.color }} />
          {s.name}
        </li>
      ))}
    </ul>
  );

  const activeDatum = active === null ? null : data[active];

  return (
    <figure className="m-0 flex flex-col gap-2" aria-labelledby={titleId}>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <figcaption id={titleId} className="text-[15px] font-semibold">
          {title}
        </figcaption>
        <button
          type="button"
          className="text-sm font-semibold text-ink-2 underline underline-offset-2"
          onClick={() => setAsTable((v) => !v)}
        >
          {asTable ? 'Xem biểu đồ' : 'Xem bảng'}
        </button>
      </div>
      {legend}

      {asTable ? (
        <div className="max-h-72 overflow-auto rounded-lg border border-line">
          <table className="w-full border-collapse text-left text-sm">
            <thead className="sticky top-0 bg-concrete-2 text-curb">
              <tr>
                <th className="px-3 py-2 font-semibold">Mốc</th>
                {series.map((s) => (
                  <th key={s.name} className="px-3 py-2 text-right font-semibold">
                    {s.name}
                  </th>
                ))}
                {series.length > 1 && <th className="px-3 py-2 text-right font-semibold">Tổng</th>}
              </tr>
            </thead>
            <tbody>
              {data.map((d, i) => (
                <tr key={d.key} className="border-t border-line">
                  <td className="px-3 py-1.5">{d.title ?? d.label}</td>
                  {d.values.map((v, j) => (
                    <td key={series[j]?.name ?? j} className="px-3 py-1.5 text-right tabular-nums">
                      {format(v)}
                    </td>
                  ))}
                  {series.length > 1 && (
                    <td className="px-3 py-1.5 text-right font-semibold tabular-nums">
                      {format(totals[i] ?? 0)}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div ref={ref} className="relative" onMouseLeave={() => setActive(null)}>
          <svg
            width={width}
            height={HEIGHT}
            role="img"
            aria-labelledby={titleId}
            className="block overflow-visible"
          >
            {ticks.map((tick) => (
              <g key={tick}>
                <line
                  x1={AXIS_LEFT}
                  x2={width}
                  y1={y(tick)}
                  y2={y(tick)}
                  className={tick === 0 ? 'stroke-curb' : 'stroke-line'}
                  strokeWidth={1}
                />
                <text
                  x={AXIS_LEFT - 8}
                  y={y(tick)}
                  dy="0.32em"
                  textAnchor="end"
                  className="fill-curb text-xs tabular-nums"
                >
                  {axisFormat(tick)}
                </text>
              </g>
            ))}
            {data.map((d, i) => {
              const x = AXIS_LEFT + i * slot + (slot - bar) / 2;
              const topIndex = d.values.findLastIndex((v) => v > 0);
              let base = 0;
              return (
                <g key={d.key} opacity={active === null || active === i ? 1 : 0.45}>
                  {d.values.map((v, j) => {
                    if (v <= 0) return null;
                    const y0 = y(base);
                    base += v;
                    const y1 = y(base);
                    // 2 px of surface between stacked segments.
                    const gap = j > 0 && y0 - y1 > GAP ? GAP : 0;
                    return (
                      <path
                        key={series[j]?.name ?? j}
                        d={segmentPath(x, y1, bar, y0 - y1 - gap, j === topIndex)}
                        fill={series[j]?.color}
                      />
                    );
                  })}
                  {i % labelEvery === 0 && (
                    <text
                      x={AXIS_LEFT + i * slot + slot / 2}
                      y={HEIGHT - 6}
                      textAnchor="middle"
                      className="fill-curb text-xs"
                    >
                      {d.label}
                    </text>
                  )}
                  {/* The hit area is the whole slot, taller and wider than the bar. */}
                  <rect
                    x={AXIS_LEFT + i * slot}
                    y={TOP}
                    width={slot}
                    height={plotHeight}
                    fill="transparent"
                    tabIndex={0}
                    aria-label={`${d.title ?? d.label}: ${
                      series.length > 1
                        ? series.map((s, j) => `${s.name} ${format(d.values[j] ?? 0)}`).join(', ')
                        : format(d.values[0] ?? 0)
                    }`}
                    onMouseEnter={() => setActive(i)}
                    onFocus={() => setActive(i)}
                    onBlur={() => setActive(null)}
                    className="outline-none focus-visible:stroke-asphalt"
                  />
                </g>
              );
            })}
          </svg>
          {activeDatum && active !== null && (
            <div
              role="status"
              className="pointer-events-none absolute top-0 z-10 min-w-36 rounded-lg border border-line bg-white px-3 py-2 text-sm shadow-md"
              style={{
                left: Math.min(
                  Math.max(0, AXIS_LEFT + active * slot + slot / 2 - 72),
                  Math.max(0, width - 160),
                ),
              }}
            >
              <p className="m-0 font-semibold">{activeDatum.title ?? activeDatum.label}</p>
              {series.map((s, j) => (
                <p key={s.name} className="m-0 flex items-center justify-between gap-3">
                  <span className="flex items-center gap-1.5 text-ink-2">
                    <span
                      aria-hidden="true"
                      className="size-2.5 rounded-[2px]"
                      style={{ background: s.color }}
                    />
                    {s.name}
                  </span>
                  <span className="tabular-nums">{format(activeDatum.values[j] ?? 0)}</span>
                </p>
              ))}
              {series.length > 1 && (
                <p className="m-0 mt-1 flex justify-between gap-3 border-t border-line pt-1 font-semibold">
                  <span>Tổng</span>
                  <span className="tabular-nums">{format(totals[active] ?? 0)}</span>
                </p>
              )}
            </div>
          )}
        </div>
      )}
    </figure>
  );
}
