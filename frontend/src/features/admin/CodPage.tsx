import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { messageFor } from '@/shared/api/messages';
import { formatDateTime, formatVnd } from '@/shared/lib/format';
import { Button } from '@/shared/ui/Button';
import { useCodCollections, useCodOutstanding, useRemitCod, type CodCollection, type CodFilter } from './cod';
import { ReasonDialog } from './ReasonDialog';
import { FIELD } from './text';

const STATUSES: { value: CodFilter['status']; label: string }[] = [
  { value: 'OUTSTANDING', label: 'Chưa nộp' },
  { value: 'REMITTED', label: 'Đã nộp' },
  { value: '', label: 'Tất cả' },
];

function readFilter(params: URLSearchParams): CodFilter {
  const status = params.get('status');
  return {
    status: status === 'REMITTED' || status === '' ? status : 'OUTSTANDING',
    driverId: params.get('driverId') ?? '',
  };
}

function short(id: string): string {
  return id.slice(0, 8);
}

/**
 * /admin/cod: cash on delivery the drivers collected. Finance sees what each driver still holds
 * and marks a collection remitted once the cash is handed over (audited, with an optional note).
 */
export default function CodPage() {
  const [params, setParams] = useSearchParams();
  const filter = readFilter(params);
  const outstanding = useCodOutstanding();
  const collections = useCodCollections(filter);
  const remit = useRemitCod();
  const [pending, setPending] = useState<CodCollection | null>(null);

  const set = (next: Partial<CodFilter>) => {
    const merged = { ...filter, ...next };
    const query: Record<string, string> = { status: merged.status };
    if (merged.driverId) query.driverId = merged.driverId;
    setParams(query);
  };

  const confirm = (note: string) => {
    if (!pending) return;
    remit.mutate({ tripId: pending.tripId, note: note.trim() }, { onSuccess: () => setPending(null) });
  };

  return (
    <div className="flex w-full flex-col gap-5 px-10 py-8 2xl:px-14">
      <h1 className="m-0 text-[28px] leading-tight font-bold">Đối soát COD</h1>
      <p className="m-0 max-w-[70ch] text-ink-2">
        Tiền thu hộ tài xế đã nhận của người nhận hàng. Khi tài xế nộp tiền, đánh dấu “Đã nộp”; thao tác được
        ghi vào nhật ký kiểm toán.
      </p>

      <section aria-labelledby="cod-held" className="flex flex-col gap-2">
        <h2 id="cod-held" className="m-0 text-lg font-bold">
          Tài xế đang giữ tiền
        </h2>
        {outstanding.isError && (
          <p role="alert" className="m-0 text-[15px]">
            {messageFor(outstanding.error)}
          </p>
        )}
        {outstanding.isSuccess && outstanding.data.length === 0 && (
          <p className="m-0 text-ink-2">Không tài xế nào đang giữ tiền thu hộ.</p>
        )}
        {outstanding.isSuccess && outstanding.data.length > 0 && (
          <ul className="m-0 flex list-none flex-wrap gap-3 p-0">
            {outstanding.data.map((held) => (
              <li key={held.driverId}>
                <button
                  type="button"
                  aria-pressed={filter.driverId === held.driverId}
                  onClick={() =>
                    set({
                      driverId: filter.driverId === held.driverId ? '' : held.driverId,
                      status: 'OUTSTANDING',
                    })
                  }
                  title={held.driverId}
                  className={`flex flex-col items-start rounded-xl border-[1.5px] px-4 py-2.5 text-left ${
                    filter.driverId === held.driverId ? 'border-asphalt bg-sign' : 'border-line bg-white'
                  }`}
                >
                  <span className="text-sm text-curb">Tài xế {short(held.driverId)}</span>
                  <strong className="text-xl tabular-nums">{formatVnd(held.amount)}</strong>
                  <span className="text-sm text-curb">{held.count} đơn</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      <div className="flex flex-wrap items-end gap-4">
        <label className="flex flex-col gap-1 text-sm text-curb">
          Trạng thái
          <select
            className={FIELD}
            value={filter.status}
            onChange={(e) => set({ status: e.target.value as CodFilter['status'] })}
          >
            {STATUSES.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        {filter.driverId && (
          <Button size="compact" variant="secondary" onClick={() => set({ driverId: '' })}>
            Bỏ lọc tài xế {short(filter.driverId)}
          </Button>
        )}
      </div>

      {collections.isPending && <div aria-hidden="true" className="h-40 animate-pulse rounded-xl bg-white" />}
      {collections.isError && (
        <div className="flex items-center gap-3">
          <p role="alert" className="m-0 text-[15px]">
            {messageFor(collections.error)}
          </p>
          <Button size="compact" variant="secondary" onClick={() => void collections.refetch()}>
            Thử lại
          </Button>
        </div>
      )}
      {collections.isSuccess && collections.data.length === 0 && (
        <p className="m-0 text-ink-2">Không có khoản thu hộ nào.</p>
      )}
      {collections.isSuccess && collections.data.length > 0 && (
        <div className="overflow-x-auto rounded-xl border border-line bg-white">
          <table className="w-full border-collapse text-left text-[15px]">
            <thead className="bg-concrete-2 text-sm text-curb">
              <tr>
                <th className="px-4 py-2.5 font-semibold">Chuyến</th>
                <th className="px-4 py-2.5 font-semibold">Tài xế</th>
                <th className="px-4 py-2.5 text-right font-semibold">Số tiền</th>
                <th className="px-4 py-2.5 font-semibold">Thu lúc</th>
                <th className="px-4 py-2.5 font-semibold">Trạng thái</th>
              </tr>
            </thead>
            <tbody>
              {collections.data.map((c) => (
                <tr key={c.tripId} className="border-t border-line">
                  <td className="px-4 py-3">
                    <Link to={`/admin/trips/${c.tripId}`} title={c.tripId}>
                      {short(c.tripId)}
                    </Link>
                  </td>
                  <td className="px-4 py-3" title={c.driverId}>
                    {short(c.driverId)}
                  </td>
                  <td className="px-4 py-3 text-right font-semibold tabular-nums">{formatVnd(c.amount)}</td>
                  <td className="px-4 py-3">{formatDateTime(c.collectedAt)}</td>
                  <td className="px-4 py-3">
                    {c.remittedAt ? (
                      <span title={c.remitNote ?? undefined}>Đã nộp {formatDateTime(c.remittedAt)}</span>
                    ) : (
                      <Button size="compact" onClick={() => setPending(c)}>
                        Đã nộp
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {pending && (
        <ReasonDialog
          title="Xác nhận tài xế đã nộp tiền"
          confirmLabel="Đã nộp"
          minLength={0}
          maxLength={300}
          busy={remit.isPending}
          error={remit.error ? messageFor(remit.error) : undefined}
          onConfirm={confirm}
          onClose={() => {
            setPending(null);
            remit.reset();
          }}
        >
          <p className="m-0 text-[15px] text-ink-2">
            Tài xế {short(pending.driverId)} nộp <strong>{formatVnd(pending.amount)}</strong> của chuyến{' '}
            {short(pending.tripId)}. Ghi chú (không bắt buộc), ví dụ nơi nộp hoặc số biên lai.
          </p>
        </ReasonDialog>
      )}
    </div>
  );
}
