import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http } from 'msw';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it } from 'vitest';
import type { CurrentUser, Role } from '@/shared/api/types';
import { useSession } from '@/shared/auth/session';
import { apiUrl, ok, server } from '@/test/server';
import DashboardPage from './DashboardPage';
import type { PaymentStats, TripStats } from './stats';

const TRIPS: TripStats = {
  from: '2026-12-12',
  to: '2026-12-18',
  zone: 'Asia/Ho_Chi_Minh',
  totals: { created: 10, completed: 7, cancelled: 2, noDriver: 1, fares: 350000, cancelRate: 0.2 },
  daily: [
    {
      date: '2026-12-18',
      created: 10,
      completed: 7,
      rides: 5,
      deliveries: 2,
      cancelled: 2,
      noDriver: 1,
      fares: 350000,
    },
  ],
  hourly: Array.from({ length: 24 }, (_, h) => (h === 8 ? 4 : 0)),
  topDrivers: [
    { driverId: '01a1aae3-2222-7000-8000-000000000002', trips: 4, fares: 200000, average: 4.5, ratings: 2 },
  ],
  codHeld: { amount: 250000, drivers: 1 },
};

const MONEY: PaymentStats = {
  from: '2026-12-12',
  to: '2026-12-18',
  currency: 'VND',
  totals: { collected: 300000, refunded: 20000, net: 280000, payments: 6, failed: 0 },
  daily: [
    {
      date: '2026-12-18',
      collected: 300000,
      rides: 200000,
      deliveries: 100000,
      fees: 0,
      refunded: 20000,
      net: 280000,
      payments: 6,
    },
  ],
};

function renderAs(roles: Role[]) {
  useSession.setState({
    status: 'authenticated',
    user: { id: 'staff-1', fullName: 'Nhân viên', roles, status: 'ACTIVE' } as CurrentUser,
  });
  const asked: string[] = [];
  server.use(
    http.get(apiUrl('/api/v1/admin/trips/stats'), ({ request }) => {
      asked.push(new URL(request.url).search);
      return ok(TRIPS);
    }),
    http.get(apiUrl('/api/v1/admin/payments/stats'), () => {
      asked.push('payments');
      return ok(MONEY);
    }),
  );
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter([{ path: '/admin/overview', element: <DashboardPage /> }], {
    initialEntries: ['/admin/overview'],
  });
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return asked;
}

describe('DashboardPage', () => {
  it('shows finance the money and the cash on delivery held', async () => {
    renderAs(['FINANCE_STAFF']);
    expect(await screen.findByText('Tiền thu về')).toBeInTheDocument();
    expect(screen.getByText('COD tài xế đang giữ')).toBeInTheDocument();
    expect(screen.getByText('20%')).toBeInTheDocument();
    expect(screen.getByRole('img', { name: 'Tiền thu mỗi ngày (trước hoàn tiền)' })).toBeInTheDocument();
  });

  it('copes with the fields the API leaves out: no rating yet, no trip booked', async () => {
    const totals: Partial<TripStats['totals']> = { ...TRIPS.totals, created: 0 };
    delete totals.cancelRate;
    server.use(
      http.get(apiUrl('/api/v1/admin/trips/stats'), () =>
        ok({
          ...TRIPS,
          totals,
          topDrivers: [
            { driverId: '01a1aae3-2222-7000-8000-000000000002', trips: 1, fares: 87000, ratings: 0 },
          ],
        }),
      ),
    );
    useSession.setState({
      status: 'authenticated',
      user: {
        id: 'staff-1',
        fullName: 'Nhân viên',
        roles: ['SUPPORT_STAFF'],
        status: 'ACTIVE',
      } as CurrentUser,
    });
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const router = createMemoryRouter([{ path: '/admin/overview', element: <DashboardPage /> }], {
      initialEntries: ['/admin/overview'],
    });
    render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    expect(await screen.findByText('Chưa có')).toBeInTheDocument();
    expect(screen.getByText('—')).toBeInTheDocument();
  });

  it('shows support staff trips only, and changes the range', async () => {
    const asked = renderAs(['SUPPORT_STAFF']);
    expect(await screen.findByText('Chuyến đã đặt')).toBeInTheDocument();
    expect(screen.queryByText('Tiền thu về')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '01a1aae3' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '30 ngày' }));
    expect(await screen.findByRole('button', { name: '30 ngày', pressed: true })).toBeInTheDocument();
    expect(asked).toEqual(['?days=7', '?days=30']);
  });
});
