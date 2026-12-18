package com.rhl.trip.infrastructure.persistence;

import com.rhl.trip.domain.Trip;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Aggregates for the dashboards; days and hours are local to {@code zone}, {@code to} is exclusive. */
public interface TripStatsRepository extends Repository<Trip, UUID> {

    interface DayCounts {
        String getDay();

        long getCreated();

        long getCompleted();

        long getRides();

        long getDeliveries();

        long getCancelled();

        long getNoDriver();

        long getFares();
    }

    /** Trips by the local day they were booked, and how they ended. */
    @Query(value = """
            select to_char(created_at at time zone :zone, 'YYYY-MM-DD') as "day",
                   count(*) as "created",
                   count(*) filter (where status = 'COMPLETED') as "completed",
                   count(*) filter (where status = 'COMPLETED' and service_type = 'RIDE') as "rides",
                   count(*) filter (where status = 'COMPLETED' and service_type = 'DELIVERY') as "deliveries",
                   count(*) filter (where status = 'CANCELLED') as "cancelled",
                   count(*) filter (where status = 'NO_DRIVER') as "noDriver",
                   coalesce(sum(quoted_fare) filter (where status = 'COMPLETED'), 0) as "fares"
            from trips
            where created_at >= :from and created_at < :to
            group by 1
            order by 1""", nativeQuery = true)
    List<DayCounts> byDay(@Param("from") Instant from, @Param("to") Instant to, @Param("zone") String zone);

    interface HourCount {
        int getHour();

        long getCount();
    }

    /** Trips booked in each local hour of the day (peak hours). */
    @Query(value = """
            select cast(extract(hour from created_at at time zone :zone) as int) as "hour", count(*) as "count"
            from trips
            where created_at >= :from and created_at < :to
            group by 1""", nativeQuery = true)
    List<HourCount> byHour(@Param("from") Instant from, @Param("to") Instant to, @Param("zone") String zone);

    interface DriverTotal {
        UUID getDriverId();

        long getTrips();

        long getFares();

        Double getAverage();

        long getRatings();
    }

    /** Drivers with the most completed trips in the range, with their all-time customer rating. */
    @Query(value = """
            select t.driver_id as "driverId", t.trips as "trips", t.fares as "fares",
                   r.average as "average", coalesce(r.ratings, 0) as "ratings"
            from (select driver_id, count(*) as trips, coalesce(sum(quoted_fare), 0) as fares
                  from trips
                  where status = 'COMPLETED' and completed_at >= :from and completed_at < :to
                  group by driver_id) t
            left join (select ratee_id, avg(stars) as average, count(*) as ratings
                       from trip_ratings where rater_type = 'CUSTOMER'
                       group by ratee_id) r on r.ratee_id = t.driver_id
            order by t.trips desc, t.fares desc
            limit :limit""", nativeQuery = true)
    List<DriverTotal> topDrivers(@Param("from") Instant from, @Param("to") Instant to, @Param("limit") int limit);

    interface CodHeld {
        long getAmount();

        long getDrivers();
    }

    @Query(value = """
            select coalesce(sum(amount), 0) as "amount", count(distinct driver_id) as "drivers"
            from cod_collections where remitted_at is null""", nativeQuery = true)
    CodHeld codHeld();

    interface WeekTotal {
        String getWeek();

        long getTrips();

        long getFares();
    }

    /** One driver's completed trips by local week (starting Monday). */
    @Query(value = """
            select to_char(date_trunc('week', completed_at at time zone :zone), 'YYYY-MM-DD') as "week",
                   count(*) as "trips", coalesce(sum(quoted_fare), 0) as "fares"
            from trips
            where driver_id = :driverId and status = 'COMPLETED'
              and completed_at >= :from and completed_at < :to
            group by 1""", nativeQuery = true)
    List<WeekTotal> driverWeeks(@Param("driverId") UUID driverId, @Param("from") Instant from,
                                @Param("to") Instant to, @Param("zone") String zone);
}
