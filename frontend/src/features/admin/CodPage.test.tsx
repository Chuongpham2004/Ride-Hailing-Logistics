import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http } from 'msw';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { describe, expect, it } from 'vitest';
import { apiUrl, ok, server } from '@/test/server';
import type { CodCollection } from './cod';
import CodPage from './CodPage';

const DRIVER = '01a1aae3-2222-7000-8000-000000000002';
const TRIP = '01a1aae3-3333-7000-8000-000000000003';

const collection = (overrides: Partial<CodCollection> = {}): CodCollection => ({
  tripId: TRIP,
  driverId: DRIVER,
  amount: 250000,
  collectedAt: '2026-12-18T03:00:00Z',
  remittedAt: null,
  remittedBy: null,
  remitNote: null,
  ...overrides,
});

describe('CodPage', () => {
  it('shows the cash each driver holds and marks a collection remitted with a note', async () => {
    let current = collection();
    const remits: unknown[] = [];
    server.use(
      http.get(apiUrl('/api/v1/admin/trips/cod/outstanding'), () =>
        ok(current.remittedAt ? [] : [{ driverId: DRIVER, amount: 250000, count: 1 }]),
      ),
      http.get(apiUrl('/api/v1/admin/trips/cod'), () => ok([current])),
      http.post(apiUrl(`/api/v1/admin/trips/cod/${TRIP}/remit`), async ({ request }) => {
        remits.push(await request.json());
        current = collection({
          remittedAt: '2026-12-18T09:00:00Z',
          remittedBy: 'finance-1',
          remitNote: 'Q1',
        });
        return ok(current);
      }),
    );
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const router = createMemoryRouter([{ path: '/admin/cod', element: <CodPage /> }], {
      initialEntries: ['/admin/cod'],
    });
    render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('button', { name: /Tài xế 01a1aae3/ })).toHaveTextContent('1 đơn');
    await userEvent.click(within(screen.getByRole('table')).getByRole('button', { name: 'Đã nộp' }));
    const dialog = screen.getByRole('dialog');
    await userEvent.type(within(dialog).getByRole('textbox'), 'Q1');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Đã nộp' }));

    expect(await screen.findByText(/Đã nộp \d/)).toBeInTheDocument();
    expect(remits).toEqual([{ note: 'Q1' }]);
    expect(await screen.findByText('Không tài xế nào đang giữ tiền thu hộ.')).toBeInTheDocument();
  });
});
