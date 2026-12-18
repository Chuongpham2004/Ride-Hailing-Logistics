import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/shared/api/client';

/** trip-service CodService.CollectionView: cash a driver collected at the door. */
export interface CodCollection {
  tripId: string;
  driverId: string;
  amount: number;
  collectedAt: string;
  remittedAt: string | null;
  remittedBy: string | null;
  remitNote: string | null;
}

/** Cash a driver still holds. */
export interface CodOutstanding {
  driverId: string;
  amount: number;
  count: number;
}

export type CodStatus = 'OUTSTANDING' | 'REMITTED';

export interface CodFilter {
  status: CodStatus | '';
  driverId: string;
}

const COD = ['admin', 'cod'] as const;

export function useCodCollections(filter: CodFilter) {
  return useQuery({
    queryKey: [...COD, 'collections', filter],
    queryFn: ({ signal }) => {
      const query = new URLSearchParams();
      if (filter.status) query.set('status', filter.status);
      if (filter.driverId) query.set('driverId', filter.driverId);
      const suffix = query.size ? `?${query}` : '';
      return api<CodCollection[]>(`/api/v1/admin/trips/cod${suffix}`, { signal });
    },
  });
}

export function useCodOutstanding() {
  return useQuery({
    queryKey: [...COD, 'outstanding'],
    queryFn: ({ signal }) => api<CodOutstanding[]>('/api/v1/admin/trips/cod/outstanding', { signal }),
  });
}

/** The driver handed the cash over; marking it again changes nothing. */
export function useRemitCod() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ tripId, note }: { tripId: string; note: string }) =>
      api<CodCollection>(`/api/v1/admin/trips/cod/${encodeURIComponent(tripId)}/remit`, {
        method: 'POST',
        body: note ? { note } : {},
      }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: COD }),
  });
}
