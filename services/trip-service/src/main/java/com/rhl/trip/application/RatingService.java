package com.rhl.trip.application;

import com.rhl.common.security.CurrentUser;
import com.rhl.common.security.Role;
import com.rhl.common.web.ApiException;
import com.rhl.trip.TripServiceProperties;
import com.rhl.trip.domain.Actor;
import com.rhl.trip.domain.ActorType;
import com.rhl.trip.domain.Trip;
import com.rhl.trip.domain.TripRating;
import com.rhl.trip.domain.TripStatus;
import com.rhl.trip.infrastructure.persistence.TripRatingRepository;
import com.rhl.trip.infrastructure.persistence.TripRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Two-way ratings after a completed trip: the customer rates the driver and the driver rates the
 * customer, once each, within {@code rhl.ratings.window}. Each side sees only the rating it gave,
 * and its own average; staff see both ratings of a trip and the drivers customers rate lowest.
 */
@Service
@RequiredArgsConstructor
public class RatingService {

    private final TripRepository trips;
    private final TripRatingRepository ratings;
    private final TripServiceProperties properties;
    private final Clock clock;

    public record RatingView(ActorType raterType, UUID raterId, UUID rateeId, int stars, String comment,
                             Instant createdAt) {

        static RatingView of(TripRating r) {
            return new RatingView(r.getRaterType(), r.getRaterId(), r.getRateeId(), r.getStars(), r.getComment(),
                    r.getCreatedAt());
        }
    }

    /**
     * The caller's side of a trip's rating.
     *
     * @param mine       the rating the caller gave, or {@code null}
     * @param canRate    the caller may rate now (completed, not rated yet, window still open)
     * @param rateBefore end of the window; {@code null} while the trip is not completed
     */
    public record MyRating(RatingView mine, boolean canRate, Instant rateBefore) {
    }

    /**
     * Ratings a person received from the other side.
     *
     * @param average  mean stars, {@code null} with no ratings yet
     * @param perStars how many ratings of 1, 2, 3, 4 and 5 stars
     */
    public record Summary(Double average, long count, List<Long> perStars) {
    }

    public record DriverScoreView(UUID driverId, double average, long count) {
    }

    @Transactional
    public RatingView rate(CurrentUser user, UUID tripId, int stars, String comment) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        Actor rater = participant(user, trip);
        if (ratings.findByTripIdAndRaterType(tripId, rater.type()).isPresent()) {
            throw ApiException.conflict("This trip has already been rated");
        }
        // A concurrent second rating fails on uq_trip_ratings_side and is answered 409 as well.
        TripRating rating = TripRating.rate(trip, rater, stars, comment, properties.ratings().window(),
                clock.instant());
        return RatingView.of(ratings.saveAndFlush(rating));
    }

    @Transactional(readOnly = true)
    public MyRating mine(CurrentUser user, UUID tripId) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        Actor rater = participant(user, trip);
        RatingView mine = ratings.findByTripIdAndRaterType(tripId, rater.type()).map(RatingView::of).orElse(null);
        Instant deadline = TripRating.deadline(trip, properties.ratings().window());
        boolean open = trip.getStatus() == TripStatus.COMPLETED && deadline != null
                && !clock.instant().isAfter(deadline);
        return new MyRating(mine, mine == null && open, deadline);
    }

    /** Drivers see what customers gave them; customers what drivers gave them. */
    @Transactional(readOnly = true)
    public Summary received(CurrentUser user) {
        ActorType from = user.has(Role.DRIVER) ? ActorType.CUSTOMER : ActorType.DRIVER;
        long[] perStars = new long[5];
        long count = 0;
        long total = 0;
        for (TripRatingRepository.StarCount c : ratings.starCounts(user.id(), from)) {
            perStars[c.getStars() - 1] = c.getCount();
            count += c.getCount();
            total += (long) c.getStars() * c.getCount();
        }
        Double average = count == 0 ? null : Math.round(total * 100.0 / count) / 100.0;
        return new Summary(average, count, Arrays.stream(perStars).boxed().toList());
    }

    /** Both ratings of a trip, for staff. */
    @Transactional(readOnly = true)
    public List<RatingView> ofTrip(UUID tripId) {
        return ratings.findByTripIdOrderByCreatedAt(tripId).stream().map(RatingView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<DriverScoreView> lowRatedDrivers(double maxAverage, int minCount, int limit) {
        return ratings.lowRatedDrivers(maxAverage, minCount, limit).stream()
                .map(s -> new DriverScoreView(s.getDriverId(), Math.round(s.getAverage() * 100.0) / 100.0,
                        s.getCount()))
                .toList();
    }

    /** The trip's customer or assigned driver; anyone else (staff included) gets 404, as for the trip itself. */
    private static Actor participant(CurrentUser user, Trip trip) {
        Actor actor = TripService.actorFor(user, trip);
        if (actor.type() != ActorType.CUSTOMER && actor.type() != ActorType.DRIVER) {
            throw ApiException.notFound("Trip");
        }
        return actor;
    }
}
