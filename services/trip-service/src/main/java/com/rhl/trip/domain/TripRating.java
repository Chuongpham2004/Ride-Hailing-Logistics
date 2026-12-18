package com.rhl.trip.domain;

import com.rhl.common.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * One side's rating of the other after a completed trip: the customer rates the driver, the
 * driver rates the customer. Once per side, within a window after completion; append-only.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Immutable
@Table(name = "trip_ratings")
public class TripRating {

    public static final int MAX_COMMENT = 300;

    @Id
    private UUID id;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rater_type", nullable = false)
    private ActorType raterType;

    @Column(name = "rater_id", nullable = false)
    private UUID raterId;

    @Column(name = "ratee_id", nullable = false)
    private UUID rateeId;

    @Column(nullable = false)
    private short stars;

    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * @param rater  the trip's customer or its assigned driver (the caller checks which one)
     * @param window how long after completion a rating is still accepted
     */
    public static TripRating rate(Trip trip, Actor rater, int stars, String comment, Duration window,
                                  Instant now) {
        if (trip.getStatus() != TripStatus.COMPLETED || trip.getCompletedAt() == null) {
            throw DomainException.invalidTripState("Only a completed trip can be rated");
        }
        if (now.isAfter(deadline(trip, window))) {
            throw DomainException.rule("The time to rate this trip is over");
        }
        if (stars < 1 || stars > 5) {
            throw DomainException.rule("Stars must be between 1 and 5");
        }
        String text = comment == null || comment.isBlank() ? null : comment.strip();
        if (text != null && text.length() > MAX_COMMENT) {
            throw DomainException.rule("Comment is at most " + MAX_COMMENT + " characters");
        }
        TripRating rating = new TripRating();
        rating.id = UuidV7.random();
        rating.tripId = trip.getId();
        rating.raterType = rater.type();
        rating.raterId = rater.id();
        rating.rateeId = switch (rater.type()) {
            case CUSTOMER -> trip.getDriverId();
            case DRIVER -> trip.getCustomerId();
            default -> throw DomainException.rule("Only the customer and the driver rate a trip");
        };
        rating.stars = (short) stars;
        rating.comment = text;
        rating.createdAt = now;
        return rating;
    }

    /** Ratings are accepted until this moment; {@code null} while the trip is not completed. */
    public static Instant deadline(Trip trip, Duration window) {
        return trip.getCompletedAt() == null ? null : trip.getCompletedAt().plus(window);
    }
}
