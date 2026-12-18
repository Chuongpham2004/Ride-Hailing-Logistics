import { Link, useSearchParams } from 'react-router';
import { messageFor } from '@/shared/api/messages';
import { Stars } from '@/shared/ratings/Stars';
import { Button } from '@/shared/ui/Button';
import { useLowRatedDrivers, type LowRatedFilter } from './ratings';
import { FIELD } from './text';

const THRESHOLDS = [3, 3.5, 4, 4.5];
const MIN_COUNTS = [1, 3, 5, 10];

function readFilter(params: URLSearchParams): LowRatedFilter {
  const maxAverage = Number(params.get('maxAverage'));
  const minCount = Number(params.get('minCount'));
  return {
    maxAverage: THRESHOLDS.includes(maxAverage) ? maxAverage : 3.5,
    minCount: MIN_COUNTS.includes(minCount) ? minCount : 3,
  };
}

/**
 * /admin/ratings: drivers customers rate lowest, to look into. Suspending happens on the driver's
 * profile page (user-service), with the reason in the audit trail.
 */
export default function RatingsPage() {
  const [params, setParams] = useSearchParams();
  const filter = readFilter(params);
  const drivers = useLowRatedDrivers(filter);
  const set = (next: Partial<LowRatedFilter>) => {
    const merged = { ...filter, ...next };
    setParams({ maxAverage: String(merged.maxAverage), minCount: String(merged.minCount) });
  };

  return (
    <div className="flex w-full flex-col gap-5 px-10 py-8 2xl:px-14">
      <h1 className="m-0 text-[28px] leading-tight font-bold">Tài xế bị đánh giá thấp</h1>
      <p className="m-0 max-w-[70ch] text-ink-2">
        Điểm trung bình khách hàng chấm sau mỗi chuyến. Mở hồ sơ tài xế để xem chi tiết hoặc tạm khoá.
      </p>

      <div className="flex flex-wrap items-end gap-4">
        <label className="flex flex-col gap-1 text-sm text-curb">
          Điểm trung bình tối đa
          <select
            className={FIELD}
            value={filter.maxAverage}
            onChange={(e) => set({ maxAverage: Number(e.target.value) })}
          >
            {THRESHOLDS.map((value) => (
              <option key={value} value={value}>
                ≤ {value.toLocaleString('vi-VN')} sao
              </option>
            ))}
          </select>
        </label>
        <label className="flex flex-col gap-1 text-sm text-curb">
          Số lượt đánh giá tối thiểu
          <select
            className={FIELD}
            value={filter.minCount}
            onChange={(e) => set({ minCount: Number(e.target.value) })}
          >
            {MIN_COUNTS.map((value) => (
              <option key={value} value={value}>
                {value} lượt
              </option>
            ))}
          </select>
        </label>
      </div>

      {drivers.isPending && <div aria-hidden="true" className="h-40 animate-pulse rounded-xl bg-white" />}
      {drivers.isError && (
        <div className="flex items-center gap-3">
          <p role="alert" className="m-0 text-[15px]">
            {messageFor(drivers.error)}
          </p>
          <Button size="compact" variant="secondary" onClick={() => void drivers.refetch()}>
            Thử lại
          </Button>
        </div>
      )}
      {drivers.isSuccess && drivers.data.length === 0 && (
        <p className="m-0 text-ink-2">Không có tài xế nào dưới ngưỡng này.</p>
      )}
      {drivers.isSuccess && drivers.data.length > 0 && (
        <div className="overflow-x-auto rounded-xl border border-line bg-white">
          <table className="w-full border-collapse text-left text-[15px]">
            <thead className="bg-concrete-2 text-sm text-curb">
              <tr>
                <th className="px-4 py-2.5 font-semibold">Tài xế</th>
                <th className="px-4 py-2.5 font-semibold">Điểm trung bình</th>
                <th className="px-4 py-2.5 font-semibold">Số lượt</th>
                <th className="px-4 py-2.5 font-semibold">Chuyến</th>
              </tr>
            </thead>
            <tbody>
              {drivers.data.map((driver) => (
                <tr key={driver.driverId} className="border-t border-line hover:bg-concrete-2">
                  <td className="px-4 py-3">
                    <Link
                      to={`/admin/drivers/${driver.driverId}`}
                      className="font-semibold"
                      title={driver.driverId}
                    >
                      Hồ sơ {driver.driverId.slice(0, 8)}
                    </Link>
                  </td>
                  <td className="px-4 py-3">
                    <Stars value={driver.average} />
                  </td>
                  <td className="px-4 py-3 tabular-nums">{driver.count}</td>
                  <td className="px-4 py-3">
                    <Link to={`/admin/trips?driverId=${driver.driverId}`}>Xem chuyến</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
