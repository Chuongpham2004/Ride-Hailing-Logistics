import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/client';

/*
 * Two-way ratings after a completed trip (trip-service RatingController): the customer rates the
 * driver, the driver rates the customer, once each within a window after completion.
 */

export interface Rating {
  raterType: 'CUSTOMER' | 'DRIVER';
  raterId: string;
  rateeId: string;
  stars: number;
  comment?: string | null;
  createdAt: string;
}

/** The caller's side of one trip's rating. */
export interface MyRating {
  mine?: Rating | null;
  canRate: boolean;
  rateBefore?: string | null;
}

/** What the other side gave the caller: average, count and how many of 1…5 stars. */
export interface RatingSummary {
  average?: number | null;
  count: number;
  perStars: number[];
}

export interface DriverScore {
  driverId: string;
  average: number;
  count: number;
}

export const MAX_COMMENT = 300;

const myRatingKey = (tripId: string) => ['trip', tripId, 'rating'] as const;
export const ratingSummaryKey = ['ratings', 'me'] as const;

export function useMyRating(tripId: string, enabled = true) {
  return useQuery({
    queryKey: myRatingKey(tripId),
    queryFn: ({ signal }) => api<MyRating>(`/api/v1/trips/${encodeURIComponent(tripId)}/rating`, { signal }),
    enabled,
  });
}

export function useRate(tripId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { stars: number; comment?: string }) =>
      api<Rating>(`/api/v1/trips/${encodeURIComponent(tripId)}/rating`, { method: 'POST', body }),
    onSettled: () => queryClient.invalidateQueries({ queryKey: myRatingKey(tripId) }),
  });
}

export function useRatingSummary() {
  return useQuery({
    queryKey: ratingSummaryKey,
    queryFn: ({ signal }) => api<RatingSummary>('/api/v1/trips/ratings/me', { signal }),
  });
}
