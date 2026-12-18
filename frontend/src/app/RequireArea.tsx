import { useState } from 'react';
import { Navigate, Outlet, useLocation } from 'react-router';
import { appArea, areaHome, areasFor, canEnter, LOGIN_PATH, type Area } from '@/shared/auth/areas';
import { logout, useSession } from '@/shared/auth/session';
import { AreaLink } from '@/shared/ui/AreaLink';
import { Button } from '@/shared/ui/Button';
import { Splash } from '@/shared/ui/Splash';

const APP_NAMES: Record<Area, string> = {
  customer: 'ứng dụng khách hàng',
  driver: 'ứng dụng tài xế',
  admin: 'trang nhân viên',
};

/**
 * Sends people to the login page, or stops an account that belongs to another actor's app. For
 * convenience only: the server checks every request (403 / 404) whatever this lets through.
 */
export function RequireArea({ area }: { area: Area }) {
  const { status, user } = useSession();
  const location = useLocation();

  if (status === 'loading') return <Splash />;
  if (status === 'anonymous' || !user) {
    const next = encodeURIComponent(location.pathname + location.search);
    return <Navigate to={`${LOGIN_PATH[area]}?next=${next}`} replace />;
  }
  if (!canEnter(area, user.roles)) return <WrongApp area={area} />;
  return <Outlet />;
}

/**
 * Signed in here with an account for another actor (e.g. a driver who signed up in the customer
 * app): this app never redirects into another area, it signs out and points to the right app.
 */
function WrongApp({ area }: { area: Area }) {
  const user = useSession((state) => state.user);
  const [busy, setBusy] = useState(false);
  const own = user ? areasFor(user.roles)[0] : undefined;

  return (
    <div className="mx-auto flex h-dvh max-w-[480px] flex-col justify-center gap-4 px-6">
      <h1 className="m-0 text-[28px] leading-tight font-bold">Sai ứng dụng</h1>
      <p className="m-0 text-ink-2">
        Tài khoản này không dùng được {APP_NAMES[area]}.
        {own && (
          <>
            {' '}
            Hãy mở{' '}
            <AreaLink area={own} to={LOGIN_PATH[own]}>
              {APP_NAMES[own]}
            </AreaLink>{' '}
            và đăng nhập ở đó.
          </>
        )}
      </p>
      <Button
        variant="dark"
        busy={busy}
        onClick={() => {
          setBusy(true);
          void logout();
        }}
      >
        Đăng xuất
      </Button>
    </div>
  );
}

/** "/" goes to this app's area, or to its login page. */
export function HomeRedirect() {
  const { status, user } = useSession();
  if (status === 'loading') return <Splash />;
  const area = appArea();
  return <Navigate to={user ? areaHome(area) : LOGIN_PATH[area]} replace />;
}
