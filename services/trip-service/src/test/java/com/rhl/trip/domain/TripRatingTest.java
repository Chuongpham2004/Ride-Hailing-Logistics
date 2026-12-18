package com.rhl.trip.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two-way ratings after a completed trip. */
class TripRatingTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private static final Duration WINDOW = Duration.ofDays(7);
    private static final MatchingPolicy POLICY =
            new MatchingPolicy(2000, 1000, 4000, Duration.ofSeconds(15), Duration.ofSeconds(30));
    private static final Stop A = new Stop(10.7725, 106.698, "Ben Thanh");
    private static final Stop B = new Stop(10.7626, 106.6822, "District 5");

    private final UUID customer = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();

    @Test
    void theCustomerRatesTheDriverAndTheDriverTheCustomer() {
        Trip trip = completed();

        TripRating byCustomer = TripRating.rate(trip, Actor.customer(customer), 5, "  Tài xế thân thiện ", WINDOW,
                NOW);
        TripRating byDriver = TripRating.rate(trip, Actor.driver(driver), 4, " ", WINDOW, NOW);

        assertThat(byCustomer.getRateeId()).isEqualTo(driver);
        assertThat(byCustomer.getStars()).isEqualTo((short) 5);
        assertThat(byCustomer.getComment()).isEqualTo("Tài xế thân thiện");
        assertThat(byDriver.getRateeId()).isEqualTo(customer);
        assertThat(byDriver.getComment()).isNull();
    }

    @Test
    void onlyACompletedTripCanBeRated() {
        Trip trip = trip();
        trip.startMatching(NOW);
        trip.assign(driver, NOW);

        assertThatThrownBy(() -> TripRating.rate(trip, Actor.customer(customer), 5, null, WINDOW, NOW))
                .isInstanceOf(DomainException.class).hasMessageContaining("completed");
    }

    @Test
    void theWindowClosesAfterTheConfiguredTime() {
        Trip trip = completed();

        assertThat(TripRating.rate(trip, Actor.customer(customer), 3, null, WINDOW, NOW.plus(WINDOW)))
                .isNotNull();
        assertThatThrownBy(() -> TripRating.rate(trip, Actor.customer(customer), 3, null, WINDOW,
                NOW.plus(WINDOW).plusSeconds(1)))
                .isInstanceOf(DomainException.class).hasMessageContaining("over");
        assertThat(TripRating.deadline(trip, WINDOW)).isEqualTo(NOW.plus(WINDOW));
    }

    @Test
    void refusesStarsOutOfRangeAndLongComments() {
        Trip trip = completed();

        assertThatThrownBy(() -> TripRating.rate(trip, Actor.customer(customer), 0, null, WINDOW, NOW))
                .hasMessageContaining("between 1 and 5");
        assertThatThrownBy(() -> TripRating.rate(trip, Actor.customer(customer), 6, null, WINDOW, NOW))
                .hasMessageContaining("between 1 and 5");
        assertThatThrownBy(() -> TripRating.rate(trip, Actor.customer(customer), 4, "x".repeat(301), WINDOW, NOW))
                .hasMessageContaining("300");
    }

    @Test
    void staffDoNotRateTrips() {
        Trip trip = completed();

        assertThatThrownBy(() -> TripRating.rate(trip, Actor.staff(UUID.randomUUID()), 1, null, WINDOW, NOW))
                .isInstanceOf(DomainException.class);
    }

    private Trip completed() {
        Trip trip = trip();
        trip.startMatching(NOW);
        trip.assign(driver, NOW);
        trip.advance(TripStatus.PICKING_UP, driver, null, 3, NOW);
        trip.advance(TripStatus.ARRIVED, driver, null, 3, NOW);
        trip.advance(TripStatus.IN_TRIP, driver, null, 3, NOW);
        trip.advance(TripStatus.COMPLETED, driver, null, 3, NOW);
        return trip;
    }

    private Trip trip() {
        return Trip.create(UUID.randomUUID(), customer, ServiceType.RIDE, A, B,
                new FareSnapshot(UUID.randomUUID(), 27_000L, "VND", BigDecimal.ONE, 1, 2_764, 452), POLICY,
                null, null, NOW);
    }
}
