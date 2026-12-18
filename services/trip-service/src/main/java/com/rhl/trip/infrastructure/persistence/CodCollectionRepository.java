package com.rhl.trip.infrastructure.persistence;

import com.rhl.trip.domain.CodCollection;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CodCollectionRepository extends JpaRepository<CodCollection, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CodCollection c where c.tripId = :tripId")
    Optional<CodCollection> findByIdForUpdate(@Param("tripId") UUID tripId);

    /**
     * Collections, newest first, all filters optional; {@code to} is exclusive.
     *
     * @param remitted {@code null} for both, else only remitted or only outstanding ones
     */
    @Query(value = """
            select * from cod_collections
            where (cast(:driverId as uuid) is null or driver_id = cast(:driverId as uuid))
              and (cast(:remitted as boolean) is null or (remitted_at is not null) = cast(:remitted as boolean))
              and (cast(:from as timestamptz) is null or collected_at >= cast(:from as timestamptz))
              and (cast(:to as timestamptz) is null or collected_at < cast(:to as timestamptz))
            order by collected_at desc
            limit :limit""", nativeQuery = true)
    List<CodCollection> search(@Param("driverId") UUID driverId, @Param("remitted") Boolean remitted,
                               @Param("from") Instant from, @Param("to") Instant to, @Param("limit") int limit);

    /** Cash each driver still holds: outstanding total and count, largest first. */
    interface Outstanding {
        UUID getDriverId();

        long getAmount();

        long getCount();
    }

    @Query(value = """
            select driver_id as "driverId", sum(amount) as "amount", count(*) as "count"
            from cod_collections
            where remitted_at is null
            group by driver_id
            order by sum(amount) desc""", nativeQuery = true)
    List<Outstanding> outstandingByDriver();
}
