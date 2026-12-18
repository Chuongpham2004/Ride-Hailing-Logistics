import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/client';
import type { DriverScore } from '@/shared/ratings/ratings';

export interface LowRatedFilter {
  maxAverage: number;
  minCount: number;
}

/** Drivers customers rate lowest (at most `maxAverage` over at least `minCount` ratings), lowest first. */
export function useLowRatedDrivers(filter: LowRatedFilter) {
  return useQuery({
    queryKey: ['admin', 'ratings', 'drivers', filter],
    queryFn: ({ signal }) =>
      api<DriverScore[]>(
        `/api/v1/admin/trips/ratings/drivers?maxAverage=${filter.maxAverage}&minCount=${filter.minCount}`,
        { signal },
      ),
  });
}
