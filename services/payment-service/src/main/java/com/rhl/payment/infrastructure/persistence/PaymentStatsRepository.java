package com.rhl.payment.infrastructure.persistence;

import com.rhl.payment.domain.Payment;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Aggregates for the finance dashboard; days are local to {@code zone}, {@code to} is exclusive. */
public interface PaymentStatsRepository extends Repository<Payment, UUID> {

    interface DayCollected {
        String getDay();

        long getCollected();

        long getRides();

        long getDeliveries();

        long getFees();

        long getPayments();
    }

    /**
     * Money collected, by the local day the payment succeeded. Filtered on {@code succeeded_at},
     * not the status: a refunded payment (PARTIALLY_REFUNDED, REFUNDED) was still collected.
     */
    @Query(value = """
            select to_char(succeeded_at at time zone :zone, 'YYYY-MM-DD') as "day",
                   coalesce(sum(amount), 0) as "collected",
                   coalesce(sum(amount) filter (where purpose = 'TRIP_FARE' and service_type = 'RIDE'), 0) as "rides",
                   coalesce(sum(amount) filter (where purpose = 'TRIP_FARE' and service_type = 'DELIVERY'), 0)
                       as "deliveries",
                   coalesce(sum(amount) filter (where purpose = 'CANCELLATION_FEE'), 0) as "fees",
                   count(*) as "payments"
            from payments
            where succeeded_at >= :from and succeeded_at < :to
            group by 1""", nativeQuery = true)
    List<DayCollected> collectedByDay(@Param("from") Instant from, @Param("to") Instant to,
                                      @Param("zone") String zone);

    interface DayRefunded {
        String getDay();

        long getRefunded();
    }

    /** Money given back, by the local day the refund completed. */
    @Query(value = """
            select to_char(completed_at at time zone :zone, 'YYYY-MM-DD') as "day",
                   coalesce(sum(amount), 0) as "refunded"
            from refunds
            where status = 'SUCCEEDED' and completed_at >= :from and completed_at < :to
            group by 1""", nativeQuery = true)
    List<DayRefunded> refundedByDay(@Param("from") Instant from, @Param("to") Instant to,
                                    @Param("zone") String zone);

    /** Payments that failed in the range and were not paid since. */
    @Query(value = """
            select count(*) from payments
            where status = 'FAILED' and updated_at >= :from and updated_at < :to""", nativeQuery = true)
    long failed(@Param("from") Instant from, @Param("to") Instant to);
}
