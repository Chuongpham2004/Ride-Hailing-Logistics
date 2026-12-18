import { Link, useSearchParams } from 'react-router';
import { messageFor } from '@/shared/api/messages';
import { useSession } from '@/shared/auth/session';
import { formatVnd } from '@/shared/lib/format';
import { Stars } from '@/shared/ratings/Stars';
import { Button } from '@/shared/ui/Button';
import { BarChart, type BarDatum } from '@/shared/ui/charts/BarChart';
import { SERIES } from '@/shared/ui/charts/palette';
import { StatTile } from '@/shared/ui/charts/StatTile';
import { RANGES, usePaymentStats, useTripStats, type RangeDays } from './stats';

const WEEKDAYS = ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'];
const count = new Intl.NumberFormat('vi-VN');
const percent = new Intl.NumberFormat('vi-VN', { style: 'percent', maximumFractionDigits: 1 });
const compact = new Intl.NumberFormat('vi-VN', { notation: 'compact', maximumFractionDigits: 1 });

/** "2026-12-18" → "18/12", and "T6 18/12" for the tooltip. */
function dayLabels(date: string): { label: string; title: string } {
  const [y, m, d] = date.split('-').map(Number) as [number, number, number];
  const label = `${String(d).padStart(2, '0')}/${String(m).padStart(2, '0')}`;
  return { label, title: `${WEEKDAYS[new Date(y, m - 1, d).getDay()]} ${label}` };
}

function readDays(params: URLSearchParams): RangeDays {
  const days = Number(params.get('days'));
  return (RANGES as readonly number[]).includes(days) ? (days as RangeDays) : 7;
}

function Problem({ error, retry }: { error: unknown; retry: () => void }) {
  return (
    <div className="flex items-center gap-3">
      <p role="alert" className="m-0 text-[15px]">
        {messageFor(error)}
      </p>
      <Button size="compact" variant="secondary" onClick={retry}>
        Thử lại
      </Button>
    </div>
  );
}

function Panel({ children }: { children: React.ReactNode }) {
  return <section className="rounded-xl border border-line bg-white p-5">{children}</section>;
}

/**
 * /admin/overview: what happened over the last 7, 30 or 90 days. Trips for every staff role;
 * money (payment-service) and cash on delivery only for finance staff and administrators.
 */
export default function DashboardPage() {
  const [params, setParams] = useSearchParams();
  const days = readDays(params);
  const roles = useSession((state) => state.user?.roles ?? []);
  const finance = roles.includes('FINANCE_STAFF') || roles.includes('ADMINISTRATOR');
  const trips = useTripStats(days);
  const money = usePaymentStats(days, finance);

  const tripDays: BarDatum[] =
    trips.data?.daily.map((d) => ({ key: d.date, ...dayLabels(d.date), values: [d.rides, d.deliveries] })) ??
    [];
  const hours: BarDatum[] =
    trips.data?.hourly.map((n, h) => ({
      key: String(h),
      label: `${h}h`,
      title: `${h}:00 – ${h}:59`,
      values: [n],
    })) ?? [];
  const moneyDays: BarDatum[] =
    money.data?.daily.map((d) => ({ key: d.date, ...dayLabels(d.date), values: [d.collected] })) ?? [];

  return (
    <div className="flex w-full flex-col gap-5 px-10 py-8 2xl:px-14">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-1">
          <h1 className="m-0 text-[28px] leading-tight font-bold">Tổng quan</h1>
          {trips.data && (
            <p className="m-0 text-ink-2">
              Từ {dayLabels(trips.data.from).label} đến {dayLabels(trips.data.to).label}, theo giờ Việt Nam.
            </p>
          )}
        </div>
        <div
          role="group"
          aria-label="Khoảng thời gian"
          className="flex gap-1 rounded-[10px] bg-concrete-2 p-1"
        >
          {RANGES.map((range) => (
            <button
              key={range}
              type="button"
              aria-pressed={days === range}
              onClick={() => setParams({ days: String(range) })}
              className={`rounded-lg px-3.5 py-1.5 text-[15px] font-semibold ${
                days === range ? 'bg-asphalt text-white' : 'text-ink-2'
              }`}
            >
              {range} ngày
            </button>
          ))}
        </div>
      </div>

      {trips.isPending && <div aria-hidden="true" className="h-64 animate-pulse rounded-xl bg-white" />}
      {trips.isError && <Problem error={trips.error} retry={() => void trips.refetch()} />}

      {trips.data && (
        <>
          <div className="grid grid-cols-[repeat(auto-fill,minmax(190px,1fr))] gap-3">
            <StatTile label="Chuyến đã đặt" value={count.format(trips.data.totals.created)} />
            <StatTile
              label="Hoàn tất"
              value={count.format(trips.data.totals.completed)}
              note={`Cước ${formatVnd(trips.data.totals.fares)}`}
            />
            <StatTile
              label="Tỉ lệ huỷ"
              value={
                trips.data.totals.cancelRate === null ? '—' : percent.format(trips.data.totals.cancelRate)
              }
              note={`${count.format(trips.data.totals.cancelled)} huỷ · ${count.format(trips.data.totals.noDriver)} không có tài xế`}
            />
            {finance && money.data && (
              <StatTile
                label="Tiền thu về"
                value={formatVnd(money.data.totals.net)}
                note={`Đã thu ${formatVnd(money.data.totals.collected)} · hoàn ${formatVnd(money.data.totals.refunded)}`}
              />
            )}
            {finance && (
              <StatTile
                label="COD tài xế đang giữ"
                value={formatVnd(trips.data.codHeld.amount)}
                note={
                  <Link to="/admin/cod">{count.format(trips.data.codHeld.drivers)} tài xế · đối soát</Link>
                }
              />
            )}
          </div>

          <Panel>
            <BarChart
              title="Chuyến hoàn tất mỗi ngày"
              data={tripDays}
              series={[
                { name: 'Chở khách', color: SERIES[0] },
                { name: 'Giao hàng', color: SERIES[1] },
              ]}
              format={(n) => count.format(n)}
            />
          </Panel>

          {finance && (
            <Panel>
              {money.isError ? (
                <Problem error={money.error} retry={() => void money.refetch()} />
              ) : (
                <BarChart
                  title="Tiền thu mỗi ngày (trước hoàn tiền)"
                  data={moneyDays}
                  series={[{ name: 'Đã thu', color: SERIES[0] }]}
                  format={formatVnd}
                  axisFormat={(n) => compact.format(n)}
                />
              )}
            </Panel>
          )}

          <div className="grid gap-5 xl:grid-cols-2">
            <Panel>
              <BarChart
                title="Chuyến được đặt theo giờ trong ngày"
                data={hours}
                series={[{ name: 'Chuyến', color: SERIES[0] }]}
                format={(n) => count.format(n)}
              />
            </Panel>
            <Panel>
              <h2 className="m-0 mb-2 text-[15px] font-semibold">Tài xế chạy nhiều nhất</h2>
              {trips.data.topDrivers.length === 0 ? (
                <p className="m-0 text-ink-2">Chưa có chuyến hoàn tất trong khoảng này.</p>
              ) : (
                <table className="w-full border-collapse text-left text-[15px]">
                  <thead className="text-sm text-curb">
                    <tr>
                      <th className="py-2 font-semibold">Tài xế</th>
                      <th className="py-2 text-right font-semibold">Chuyến</th>
                      <th className="py-2 text-right font-semibold">Cước</th>
                      <th className="py-2 pl-4 font-semibold">Đánh giá</th>
                    </tr>
                  </thead>
                  <tbody>
                    {trips.data.topDrivers.map((driver) => (
                      <tr key={driver.driverId} className="border-t border-line">
                        <td className="py-2">
                          <Link to={`/admin/trips?driverId=${driver.driverId}`} title={driver.driverId}>
                            {driver.driverId.slice(0, 8)}
                          </Link>
                        </td>
                        <td className="py-2 text-right tabular-nums">{count.format(driver.trips)}</td>
                        <td className="py-2 text-right tabular-nums">{formatVnd(driver.fares)}</td>
                        <td className="py-2 pl-4">
                          {driver.average === null ? (
                            <span className="text-curb">Chưa có</span>
                          ) : (
                            <Stars value={driver.average} />
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </Panel>
          </div>
        </>
      )}
    </div>
  );
}
