import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { apiUrl, ok, server } from '@/test/server';
import { RatingCard } from './RatingCard';

function renderCard() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <RatingCard tripId="trip-1" other="tài xế" />
    </QueryClientProvider>,
  );
}

describe('RatingCard', () => {
  it('asks for stars, sends them with the comment and then shows the rating given', async () => {
    let sent: unknown = null;
    let rated = false;
    server.use(
      http.get(apiUrl('/api/v1/trips/trip-1/rating'), () =>
        ok(
          rated
            ? {
                mine: {
                  raterType: 'CUSTOMER',
                  raterId: 'c1',
                  rateeId: 'd1',
                  stars: 4,
                  comment: 'Đúng giờ',
                  createdAt: '2026-12-18T10:00:00Z',
                },
                canRate: false,
              }
            : { canRate: true, rateBefore: '2026-12-25T10:00:00Z' },
        ),
      ),
      http.post(apiUrl('/api/v1/trips/trip-1/rating'), async ({ request }) => {
        sent = await request.json();
        rated = true;
        return ok({}, 201);
      }),
    );
    renderCard();

    await userEvent.click(await screen.findByRole('button', { name: 'Gửi đánh giá' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Chọn số sao');
    expect(sent).toBeNull();

    await userEvent.click(screen.getByLabelText('4 sao, Tốt'));
    await userEvent.type(screen.getByLabelText('Nhận xét (không bắt buộc)'), '  Đúng giờ ');
    await userEvent.click(screen.getByRole('button', { name: 'Gửi đánh giá' }));

    expect(await screen.findByRole('heading', { name: 'Bạn đã đánh giá tài xế' })).toBeInTheDocument();
    expect(sent).toEqual({ stars: 4, comment: 'Đúng giờ' });
    expect(screen.getByText('“Đúng giờ”')).toBeInTheDocument();
  });

  it('shows nothing once the time to rate is over', async () => {
    let asked = false;
    server.use(
      http.get(apiUrl('/api/v1/trips/trip-1/rating'), () => {
        asked = true;
        return ok({ canRate: false, rateBefore: '2026-12-01T10:00:00Z' });
      }),
    );
    renderCard();
    await vi.waitFor(() => expect(asked).toBe(true));
    expect(screen.queryByRole('button', { name: 'Gửi đánh giá' })).not.toBeInTheDocument();
  });
});
