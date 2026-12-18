import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/api/client';

/** trip-service TripStatsService.Overview: trips by local day (Asia/Ho_Chi_Minh). */
export interface TripStats {
  from: string;
  to: string;
  zone: string;
  totals: {
    created: number;
    completed: number;
    cancelled: number;
    noDriver: number;
    fares: number;
    cancelRate: number | null;
  };
  daily: {
    date: string;
    created: number;
    completed: number;
    rides: number;
    deliveries: number;
    cancelled: number;
    noDriver: number;
    fares: number;
  }[];
  /** Trips booked in each local hour, 0 to 23. */
  hourly: number[];
  topDrivers: { driverId: string; trips: number; fares: number; average: number | null; ratings: number }[];
  codHeld: { amount: number; drivers: number };
}

/** payment-service PaymentStats.Overview: money by local day. */
export interface PaymentStats {
  from: string;
  to: string;
  currency: string;
  totals: { collected: number; refunded: number; net: number; payments: number; failed: number };
  daily: {
    date: string;
    collected: number;
    rides: number;
    deliveries: number;
    fees: number;
    refunded: number;
    net: number;
    payments: number;
  }[];
}

export const RANGES = [7, 30, 90] as const;
export type RangeDays = (typeof RANGES)[number];

export function useTripStats(days: RangeDays) {
  return useQuery({
    queryKey: ['admin', 'stats', 'trips', days],
    queryFn: ({ signal }) => api<TripStats>(`/api/v1/admin/trips/stats?days=${days}`, { signal }),
  });
}

/** Only for finance staff and administrators; the others never ask. */
export function usePaymentStats(days: RangeDays, enabled: boolean) {
  return useQuery({
    queryKey: ['admin', 'stats', 'payments', days],
    queryFn: ({ signal }) => api<PaymentStats>(`/api/v1/admin/payments/stats?days=${days}`, { signal }),
    enabled,
  });
}
