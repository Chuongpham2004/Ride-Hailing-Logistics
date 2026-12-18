import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/client';

/** trip-service TripStatsService.Week: completed trips and their quoted fares, Monday to Sunday. */
export interface DriverWeek {
  weekStart: string;
  trips: number;
  fares: number;
}

export function useMyWeeks(weeks = 8) {
  return useQuery({
    queryKey: ['driver', 'stats', 'weeks', weeks],
    queryFn: ({ signal }) => api<DriverWeek[]>(`/api/v1/trips/stats/me?weeks=${weeks}`, { signal }),
  });
}
