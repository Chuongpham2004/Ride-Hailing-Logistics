import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { messageFor } from '@/shared/api/messages';
import type { DriverDocument, DriverProfile } from '@/shared/api/types';
import { useSession } from '@/shared/auth/session';
import { formatDate, formatVnd } from '@/shared/lib/format';
import { useRatingSummary } from '@/shared/ratings/ratings';
import { Stars } from '@/shared/ratings/Stars';
import { Button } from '@/shared/ui/Button';
import { BarChart } from '@/shared/ui/charts/BarChart';
import { SERIES } from '@/shared/ui/charts/palette';
import { DOCUMENT_NAMES, todayIso } from './onboarding';
import { SERVICE_NAMES, useDriverProfile, VEHICLE_NAMES } from './profile';
import { SignOutButton } from './SignOutButton';
import { useMyWeeks } from './stats';

/** Warn this many days before a document runs out: an expired one blocks going online. */
const EXPIRY_WARNING_DAYS = 30;

/** /driver/profile: read-only view of the approved profile, vehicles and papers. */
export default function DriverProfilePage() {
  const { data: profile, isPending, error, refetch } = useDriverProfile();
  const user = useSession((state) => state.user);

  return (
    <div className="flex h-full flex-col gap-5 overflow-y-auto px-5 py-8 lg:page-column lg:py-12">
      <h1 className="m-0 text-[28px] leading-tight font-bold">
        {profile?.fullName ?? user?.fullName ?? 'Hồ sơ'}
      </h1>
      {isPending && <div aria-hidden="true" className="h-40 animate-pulse rounded-xl bg-concrete-2" />}
      {error && (
        <div className="flex flex-col gap-3">
          <p role="alert" className="m-0 text-[15px]">
            {messageFor(error)}
          </p>
          <Button variant="secondary" onClick={() => void refetch()}>
            Thử lại
          </Button>
        </div>
      )}
      {profile && <MyWeeks />}
      {profile && <MyScore />}
      {profile && <Details profile={profile} />}
      <Link to="/driver/activity" className="font-semibold">
        Lịch sử chuyến
      </Link>
      <SignOutButton className="mt-auto" />
    </div>
  );
}

const compactVnd = new Intl.NumberFormat('vi-VN', { notation: 'compact', maximumFractionDigits: 1 });

/** "2026-12-14" → "14/12". */
function shortDate(iso: string): string {
  const [, m, d] = iso.split('-');
  return `${d}/${m}`;
}

/** Completed trips' fares over the last eight weeks, this week last. */
function MyWeeks() {
  const weeks = useMyWeeks();
  if (!weeks.data) return null;
  const thisWeek = weeks.data.at(-1);
  return (
    <section className="flex flex-col gap-3 rounded-xl border border-line p-4">
      <h2 className="m-0 text-base font-bold">Thu nhập 8 tuần</h2>
      {thisWeek && (
        <p className="m-0 text-[15px] text-ink-2">
          Tuần này: <strong className="text-asphalt">{formatVnd(thisWeek.fares)}</strong> từ {thisWeek.trips}{' '}
          chuyến (cước báo giá, trước phí nền tảng).
        </p>
      )}
      <BarChart
        title="Cước các chuyến hoàn tất mỗi tuần"
        data={weeks.data.map((w) => ({
          key: w.weekStart,
          label: shortDate(w.weekStart),
          title: `Tuần từ ${shortDate(w.weekStart)} · ${w.trips} chuyến`,
          values: [w.fares],
        }))}
        series={[{ name: 'Cước', color: SERIES[0] }]}
        format={formatVnd}
        axisFormat={(n) => compactVnd.format(n)}
      />
    </section>
  );
}

/** What customers gave this driver after their trips. */
function MyScore() {
  const summary = useRatingSummary();
  if (!summary.data) return null;
  const { average, count, perStars } = summary.data;
  return (
    <section className="flex flex-col gap-2 rounded-xl border border-line p-4">
      <h2 className="m-0 text-base font-bold">Đánh giá từ khách hàng</h2>
      {average == null ? (
        <p className="m-0 text-[15px] text-ink-2">Chưa có đánh giá nào.</p>
      ) : (
        <>
          <p className="m-0 flex items-baseline gap-2">
            <Stars value={average} className="text-xl" />
            <span className="text-sm text-curb">trên {count} lượt</span>
          </p>
          <dl className="m-0 flex flex-col gap-1 text-sm">
            {[5, 4, 3, 2, 1].map((stars) => {
              const n = perStars[stars - 1] ?? 0;
              return (
                <div key={stars} className="flex items-center gap-2">
                  <dt className="w-10 shrink-0 text-curb">{stars} sao</dt>
                  <dd className="m-0 flex flex-1 items-center gap-2">
                    <span className="h-2 flex-1 rounded-full bg-concrete-2">
                      <span
                        className="block h-2 rounded-full bg-asphalt"
                        style={{ width: `${count ? (n / count) * 100 : 0}%` }}
                      />
                    </span>
                    <span className="w-6 text-right tabular-nums">{n}</span>
                  </dd>
                </div>
              );
            })}
          </dl>
        </>
      )}
    </section>
  );
}

function Details({ profile }: { profile: DriverProfile }) {
  const user = useSession((state) => state.user);
  const vehicles = profile.vehicles.filter((v) => v.status === 'ACTIVE');
  const documents = profile.documents.filter((d) => d.status === 'ACTIVE');
  const plate = (id?: string) => profile.vehicles.find((v) => v.id === id)?.plateNumber;

  return (
    <>
      <dl className="m-0 flex flex-col text-[15px]">
        <Row label="Loại chuyến" value={profile.serviceTypes.map((s) => SERVICE_NAMES[s]).join(', ')} />
        {profile.dateOfBirth && <Row label="Ngày sinh" value={formatDate(profile.dateOfBirth)} />}
        {user?.email && (
          <Row
            label="Email"
            value={user.email}
            note={<VerifiedNote channel="email" verified={user.emailVerified} />}
          />
        )}
        {user?.phone && (
          <Row
            label="Số điện thoại"
            value={user.phone}
            note={<VerifiedNote channel="phone" verified={user.phoneVerified} />}
          />
        )}
      </dl>

      <section className="flex flex-col gap-2">
        <h2 className="m-0 text-lg font-bold">Xe</h2>
        {vehicles.length === 0 && <p className="m-0 text-[15px] text-curb">Chưa có xe nào đang dùng.</p>}
        <ul className="m-0 flex list-none flex-col gap-2 p-0">
          {vehicles.map((v) => (
            <li key={v.id} className="rounded-[10px] bg-concrete-2 px-3.5 py-2.5 text-[15px]">
              <strong className="font-plate text-lg tracking-wide">{v.plateNumber}</strong> ·{' '}
              {VEHICLE_NAMES[v.type]}, {v.brand} {v.model}, {v.color} ({v.manufactureYear})
              {v.id === profile.activeVehicleId && <span className="text-go"> · đang dùng</span>}
            </li>
          ))}
        </ul>
      </section>

      <section className="flex flex-col gap-2">
        <h2 className="m-0 text-lg font-bold">Giấy tờ</h2>
        <ul className="m-0 flex list-none flex-col p-0">
          {documents.map((d) => (
            <li key={d.id}>
              <DocumentRow document={d} plate={plate(d.vehicleId)} />
            </li>
          ))}
        </ul>
        {profile.reviewStatus === 'APPROVED' && (
          <p className="m-0 text-sm text-curb">
            Hồ sơ đã duyệt không tự sửa được; cần thay giấy tờ thì liên hệ tổng đài.
          </p>
        )}
      </section>
    </>
  );
}

function VerifiedNote({ channel, verified }: { channel: 'email' | 'phone'; verified: boolean }) {
  return verified ? (
    <>Đã xác minh</>
  ) : (
    <Link to={`/verify/${channel}?next=/driver/profile`} className="font-semibold">
      Xác minh
    </Link>
  );
}

function Row({ label, value, note }: { label: string; value: string; note?: ReactNode }) {
  return (
    <div className="flex flex-col gap-0.5 border-t border-dashed border-line py-3">
      <dt className="text-sm text-curb">{label}</dt>
      <dd className="m-0 flex flex-wrap items-baseline justify-between gap-2">
        <span className="font-semibold">{value}</span>
        {note && <span className="text-sm text-curb">{note}</span>}
      </dd>
    </div>
  );
}

function daysUntil(isoDate: string, today: string): number {
  return Math.round((Date.parse(isoDate) - Date.parse(today)) / 86_400_000);
}

function DocumentRow({ document, plate }: { document: DriverDocument; plate?: string }) {
  const today = todayIso();
  const left = document.expiresOn ? daysUntil(document.expiresOn, today) : null;
  const expiry =
    left === null
      ? null
      : left <= 0
        ? { text: `Đã hết hạn ${formatDate(document.expiresOn!)}`, tone: 'text-stop font-semibold' }
        : left <= EXPIRY_WARNING_DAYS
          ? { text: `Còn ${left} ngày (hết hạn ${formatDate(document.expiresOn!)})`, tone: 'text-stop' }
          : { text: `Hết hạn ${formatDate(document.expiresOn!)}`, tone: 'text-curb' };
  return (
    <div className="flex flex-col gap-0.5 border-t border-dashed border-line py-3 text-[15px]">
      <span className="font-semibold">
        {DOCUMENT_NAMES[document.type]}
        {plate && <span className="font-normal text-curb"> · {plate}</span>}
      </span>
      <span className="text-sm text-curb">
        Số {document.documentNumber}
        {document.hasFile ? ' · có ảnh' : ''}
      </span>
      {expiry && <span className={`text-sm ${expiry.tone}`}>{expiry.text}</span>}
    </div>
  );
}
