package com.rhl.trip.infrastructure.persistence;

import com.rhl.trip.domain.ActorType;
import com.rhl.trip.domain.TripRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripRatingRepository extends JpaRepository<TripRating, UUID> {

    Optional<TripRating> findByTripIdAndRaterType(UUID tripId, ActorType raterType);

    List<TripRating> findByTripIdOrderByCreatedAt(UUID tripId);

    /** How many ratings of each star count {@code rateeId} received from the other side. */
    interface StarCount {
        short getStars();

        long getCount();
    }

    @Query("""
            select r.stars as stars, count(r) as count from TripRating r
            where r.rateeId = :ratee and r.raterType = :raterType
            group by r.stars""")
    List<StarCount> starCounts(@Param("ratee") UUID ratee, @Param("raterType") ActorType raterType);

    /** A driver's score from customers. */
    interface DriverScore {
        UUID getDriverId();

        double getAverage();

        long getCount();
    }

    /** Drivers whose average from customers is at most {@code maxAverage}, over enough ratings; lowest first. */
    @Query(value = """
            select ratee_id as "driverId", avg(stars) as "average", count(*) as "count"
            from trip_ratings
            where rater_type = 'CUSTOMER'
            group by ratee_id
            having count(*) >= :minCount and avg(stars) <= :maxAverage
            order by avg(stars), count(*) desc
            limit :limit""", nativeQuery = true)
    List<DriverScore> lowRatedDrivers(@Param("maxAverage") double maxAverage, @Param("minCount") int minCount,
                                      @Param("limit") int limit);
}
