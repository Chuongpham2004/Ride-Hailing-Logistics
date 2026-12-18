package com.rhl.trip;

import com.rhl.common.web.ApiException;
import com.rhl.common.web.ErrorCode;
import com.rhl.trip.domain.DriverCandidate;
import com.rhl.trip.domain.FareSnapshot;
import com.rhl.trip.domain.ServiceType;
import com.rhl.trip.domain.Stop;
import com.rhl.trip.infrastructure.client.LocationClient;
import com.rhl.trip.infrastructure.client.PricingClient;
import com.rhl.trip.infrastructure.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end against real PostgreSQL, Redis and Kafka (UC-03, UC-06, FR-TRIP, FR-MAT, FR-CAN).
 * location-service is replaced by a mock that returns the candidates each test needs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = {
        // Tokens are injected with spring-security-test, so the JWKS endpoint is never called.
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:1/jwks.json",
        "rhl.matching.offer-timeout=2s",
        "rhl.matching.matching-timeout=6s",
        "rhl.matching.max-radius-meters=4000",
        "rhl.matching.hold-grace=1s",
        "rhl.matching.tick-interval=200ms",
        "rhl.outbox.poll-interval=50ms"})
class TripServiceIT {

    private static final Map<String, Object> PICKUP =
            Map.of("latitude", 10.7725, "longitude", 106.698, "address", "Cho Ben Thanh, Quan 1");
    private static final Map<String, Object> DROPOFF =
            Map.of("latitude", 10.7626, "longitude", 106.6822, "address", "DH Khoa hoc Tu nhien, Quan 5");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.9.1");

    @MockitoBean
    LocationClient location;

    @MockitoBean
    PricingClient pricing;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redisTemplate;

    @Test
    void rideIsCreatedOnceMatchedToTheNearestDriverAndCompletedOnce() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID near = UUID.randomUUID();
        UUID far = UUID.randomUUID();
        candidates(new DriverCandidate(far, 800, 500), new DriverCandidate(near, 300, 900));

        String key = "create-" + UUID.randomUUID();
        UUID quoteId = quote(customer, "1.00");
        JsonNode trip = data(book(customer, key, quoteId, null).andExpect(status().isCreated()));
        String tripId = trip.path("id").asString();
        assertThat(trip.path("status").asString()).isEqualTo("MATCHING");
        // Route and price come from the quote (BR-007).
        assertThat(trip.path("pickup").path("address").asString()).isEqualTo(PICKUP.get("address"));
        assertThat(trip.path("fare").path("quoteId").asString()).isEqualTo(quoteId.toString());
        assertThat(trip.path("fare").path("quotedFare").asLong()).isEqualTo(27_000);

        // Retry with the same key returns the same trip; a different body under it is refused (COM-008).
        assertThat(data(book(customer, key, quoteId, null).andExpect(status().isCreated())).path("id").asString())
                .isEqualTo(tripId);
        book(customer, key, quote(customer, "1.00"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trips WHERE customer_id = ?", Integer.class, customer))
                .isEqualTo(1);

        // The nearest driver gets the offer, with the pickup but not the drop-off (BR-013).
        JsonNode offer = awaitOffer(near);
        assertThat(offer.path("tripId").asString()).isEqualTo(tripId);
        assertThat(offer.path("estimatedPickupDistanceMeters").asInt()).isEqualTo(300);
        assertThat(offer.has("dropoff")).isFalse();
        assertThat(pendingOffers(far)).isEmpty();
        String offerId = offer.path("id").asString();
        assertThat(redisTemplate.opsForValue().get("dispatch:driver-hold:" + near)).isEqualTo(offerId);

        // Nobody else can see the trip or take the offer.
        perform(get("/api/v1/trips/" + tripId), customerToken(UUID.randomUUID())).andExpect(status().isNotFound());
        perform(post("/api/v1/offers/" + offerId + "/accept"), driverToken(far)).andExpect(status().isNotFound());

        // Ten simultaneous accepts: one assignment, the same answer for every retry (UC-06).
        List<Integer> statuses = concurrently(10, () -> perform(post("/api/v1/offers/" + offerId + "/accept"),
                driverToken(near)).andReturn().getResponse().getStatus());
        assertThat(statuses).containsOnly(200);
        perform(get("/api/v1/trips/" + tripId), customerToken(customer))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.driverId").value(near.toString()));
        assertThat(count("SELECT COUNT(*) FROM trip_status_history WHERE trip_id = ? AND to_status = 'ACCEPTED'",
                tripId)).isEqualTo(1);
        assertThat(redisTemplate.hasKey("dispatch:driver-hold:" + near)).isFalse();

        // The driver cannot skip steps; the customer cannot drive the trip.
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(near))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRIP_STATE"));
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), customerToken(customer))
                .andExpect(status().isForbidden());

        // The pickup code is the customer's to hand over; the driver never sees it (README §6).
        String pickupCode = data(perform(get("/api/v1/trips/" + tripId), customerToken(customer)))
                .path("pickupCode").asString();
        assertThat(pickupCode).matches("^[0-9]{4}$");
        assertThat(data(perform(get("/api/v1/trips/" + tripId), driverToken(near))).has("pickupCode")).isFalse();
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(near)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(near)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(near))
                .andExpect(status().isUnprocessableEntity());
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(near), Map.of("code", pickupCode))
                .andExpect(status().isOk());
        // The driver completes about 1.2 km short of the drop-off: recorded and flagged for support.
        when(location.current(near)).thenReturn(Optional.of(new LocationClient.DriverPosition(10.7700, 106.6900)));
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(near)).andExpect(status().isOk());
        JsonNode completion = data(perform(get("/api/v1/admin/trips/" + tripId), staffToken(UUID.randomUUID())))
                .path("completion");
        assertThat(completion.path("latitude").asDouble()).isEqualTo(10.7700);
        assertThat(completion.path("distanceToDropoffMeters").asInt()).isBetween(1000, 1400);
        assertThat(completion.path("awayFromDropoff").asBoolean()).isTrue();
        // A retried completion changes nothing and publishes nothing (BR-009).
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(near))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        perform(get("/api/v1/trips/" + tripId + "/history"), customerToken(customer))
                .andExpect(jsonPath("$.data[*].toStatus").value(org.hamcrest.Matchers.contains("CREATED", "MATCHING",
                        "ACCEPTED", "PICKING_UP", "ARRIVED", "IN_TRIP", "COMPLETED")));
        perform(get("/api/v1/trips"), driverToken(near))
                .andExpect(jsonPath("$.data.items[0].id").value(tripId));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(count(
                "SELECT COUNT(*) FROM outbox_events WHERE message_key = ? AND status = 'PENDING'", tripId))
                .isZero());
        List<JsonNode> events = consume(Topics.TRIP_EVENTS, tripId, 6);
        assertThat(events).extracting(e -> e.path("eventType").asString()).containsExactly("TripRequested",
                "TripAccepted", "TripStatusChanged", "TripStatusChanged", "TripStatusChanged", "TripCompleted");
        assertThat(events).extracting(e -> e.path("aggregateVersion").asLong()).isSorted().doesNotHaveDuplicates();
        assertThat(events.getLast().path("payload").path("driverId").asString()).isEqualTo(near.toString());
        // pricing-service settles the booked quote from TripCompleted.
        assertThat(events.getLast().path("payload").path("quoteId").asString()).isEqualTo(quoteId.toString());

        List<JsonNode> offers = consume(Topics.DISPATCH_OFFERS, near.toString(), 1);
        assertThat(offers.getFirst().path("eventType").asString()).isEqualTo("DriverOfferCreated");
    }

    @Test
    void declinedAndUnansweredOffersMoveOnUntilMatchingGivesUp() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        candidates(new DriverCandidate(first, 200, 100), new DriverCandidate(second, 900, 100));

        String tripId = data(createTrip(customer, "decline-" + UUID.randomUUID())).path("id").asString();

        String firstOffer = awaitOffer(first).path("id").asString();
        perform(post("/api/v1/offers/" + firstOffer + "/decline"), driverToken(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DECLINED"));
        perform(post("/api/v1/offers/" + firstOffer + "/accept"), driverToken(first))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFER_EXPIRED"));

        // The second driver is offered next and lets it expire.
        String secondOffer = awaitOffer(second).path("id").asString();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT status FROM driver_offers WHERE id = ?::uuid", String.class, secondOffer))
                .isEqualTo("EXPIRED"));

        // Nobody left within the maximum radius: NO_DRIVER at the deadline (README §5.2).
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                perform(get("/api/v1/trips/" + tripId), customerToken(customer))
                        .andExpect(jsonPath("$.data.status").value("NO_DRIVER")));
        assertThat(jdbc.queryForObject("SELECT matching_radius_meters FROM trips WHERE id = ?::uuid", Integer.class,
                tripId)).isEqualTo(4000);
        assertThat(jdbc.queryForList("SELECT event_type FROM outbox_events WHERE message_key IN (?, ?) ORDER BY id",
                String.class, first.toString(), second.toString()))
                .containsExactly("DriverOfferCreated", "DriverOfferDeclined", "DriverOfferCreated",
                        "DriverOfferExpired");
        assertThat(jdbc.queryForObject("""
                        SELECT envelope->'payload'->>'newStatus' FROM outbox_events
                        WHERE message_key = ? AND event_type = 'TripStatusChanged'
                        """, String.class, tripId)).isEqualTo("NO_DRIVER");
    }

    @Test
    void cancellingWhileMatchingWithdrawsTheOfferAndCustomersHaveOneActiveTrip() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 400, 100));

        String tripId = data(createTrip(customer, "cancel-" + UUID.randomUUID())).path("id").asString();
        createTrip(customer, "second-" + UUID.randomUUID())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));

        String offerId = awaitOffer(driver).path("id").asString();
        Map<String, Object> cancel = Map.of("reason", "CHANGED_MIND", "note", "Plans changed");
        perform(post("/api/v1/trips/" + tripId + "/cancel"), customerToken(customer), cancel)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("CUSTOMER"));
        // Cancelling twice is idempotent: still one cancellation event.
        perform(post("/api/v1/trips/" + tripId + "/cancel"), customerToken(customer), cancel)
                .andExpect(status().isOk());

        perform(post("/api/v1/offers/" + offerId + "/accept"), driverToken(driver))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFER_EXPIRED"));
        assertThat(count("SELECT COUNT(*) FROM outbox_events WHERE message_key = ? AND event_type = 'TripCancelled'",
                tripId)).isEqualTo(1);
        // What pricing-service needs for the fee decision.
        JsonNode cancelledPayload = json.readTree(jdbc.queryForObject("SELECT envelope::text FROM outbox_events "
                + "WHERE message_key = ? AND event_type = 'TripCancelled'", String.class, tripId)).path("payload");
        assertThat(cancelledPayload.path("serviceType").asString()).isEqualTo("RIDE");
        assertThat(cancelledPayload.path("quoteId").asString()).isNotBlank();
        assertThat(cancelledPayload.has("acceptedAt")).isFalse();
        assertThat(jdbc.queryForObject("SELECT envelope->'payload'->>'reason' FROM outbox_events "
                + "WHERE message_key = ? AND event_type = 'DriverOfferCancelled'", String.class, driver.toString()))
                .isEqualTo("TRIP_CANCELLED");
        assertThat(redisTemplate.hasKey("dispatch:driver-hold:" + driver)).isFalse();

        // The customer is free to book again.
        String next = data(createTrip(customer, "again-" + UUID.randomUUID())).path("id").asString();
        awaitOffer(driver);
        perform(post("/api/v1/trips/" + next + "/cancel"), customerToken(customer), cancel).andExpect(status().isOk());
    }

    @Test
    void aDriverOnATripIsNeverOfferedAnother() throws Exception {
        UUID busy = UUID.randomUUID();
        UUID free = UUID.randomUUID();
        candidates(new DriverCandidate(busy, 100, 100));
        String first = data(createTrip(UUID.randomUUID(), "busy-" + UUID.randomUUID())).path("id").asString();
        String offerId = awaitOffer(busy).path("id").asString();
        perform(post("/api/v1/offers/" + offerId + "/accept"), driverToken(busy)).andExpect(status().isOk());

        // location-service may still list the busy driver (its trip.events consumer lags); trip-service filters.
        candidates(new DriverCandidate(busy, 50, 100), new DriverCandidate(free, 700, 100));
        UUID otherCustomer = UUID.randomUUID();
        String second = data(createTrip(otherCustomer, "free-" + UUID.randomUUID())).path("id").asString();
        assertThat(awaitOffer(free).path("tripId").asString()).isEqualTo(second);
        assertThat(pendingOffers(busy)).isEmpty();

        Map<String, Object> cancel = Map.of("reason", "OTHER");
        perform(post("/api/v1/trips/" + second + "/cancel"), customerToken(otherCustomer), cancel)
                .andExpect(status().isOk());
        perform(post("/api/v1/trips/" + first + "/cancel"), driverToken(busy), Map.of("reason", "VEHICLE_ISSUE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cancelledBy").value("DRIVER"));
    }

    @Test
    void endpointsEnforceAuthenticationRolesAndInput() throws Exception {
        mvc.perform(get("/api/v1/trips")).andExpect(status().isUnauthorized());
        createTrip(UUID.randomUUID(), "x").andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/trips").with(driverToken(UUID.randomUUID()))
                        .header("Idempotency-Key", "driver-key-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("quoteId", UUID.randomUUID()))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/trips").with(customerToken(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("quoteId", UUID.randomUUID()))))
                .andExpect(status().isBadRequest());
        // The route can no longer be sent by the client: only a quote.
        mvc.perform(post("/api/v1/trips").with(customerToken(UUID.randomUUID()))
                        .header("Idempotency-Key", "no-quote-123")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("serviceType", "RIDE", "pickup", PICKUP,
                                "dropoff", DROPOFF))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        perform(get("/api/v1/offers"), customerToken(UUID.randomUUID())).andExpect(status().isForbidden());
    }

    /** BR-006: a surge is booked only at the multiplier the customer confirmed. */
    @Test
    void aSurgedQuoteIsBookedOnlyWithItsMultiplierConfirmed() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID quoteId = quote(customer, "1.50");

        book(customer, "surge-a-" + UUID.randomUUID(), quoteId, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        book(customer, "surge-b-" + UUID.randomUUID(), quoteId, "1.40")
                .andExpect(status().isUnprocessableEntity());
        String tripId = data(book(customer, "surge-c-" + UUID.randomUUID(), quoteId, "1.50")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fare.surgeMultiplier").value(1.5))).path("id").asString();

        perform(post("/api/v1/trips/" + tripId + "/cancel"), customerToken(customer), Map.of("reason", "OTHER"))
                .andExpect(status().isOk());
    }

    @Test
    void aQuoteBuysOneTripAndPricingAnswersArePassedOn() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID quoteId = quote(customer, "1.00");
        String key = "once-" + UUID.randomUUID();
        String tripId = data(book(customer, key, quoteId, null).andExpect(status().isCreated())).path("id").asString();
        perform(post("/api/v1/trips/" + tripId + "/cancel"), customerToken(customer), Map.of("reason", "OTHER"))
                .andExpect(status().isOk());

        // The same quote cannot buy a second trip.
        book(customer, "twice-" + UUID.randomUUID(), quoteId, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // Once the quote has expired a retry with the original key still returns the original trip.
        when(pricing.validQuote(eq(quoteId), eq(customer)))
                .thenThrow(new ApiException(ErrorCode.QUOTE_EXPIRED, "The quote expired"));
        assertThat(data(book(customer, key, quoteId, null).andExpect(status().isCreated())).path("id").asString())
                .isEqualTo(tripId);
        book(customer, "late-" + UUID.randomUUID(), quoteId, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));

        UUID down = UUID.randomUUID();
        when(pricing.validQuote(eq(down), eq(customer)))
                .thenThrow(new ApiException(ErrorCode.DEPENDENCY_UNAVAILABLE, "Pricing is down"));
        book(customer, "down-" + UUID.randomUUID(), down, null)
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trips WHERE customer_id = ?", Integer.class, customer))
                .isEqualTo(1);
    }

    /** UC-05: recipient data only for participants, codes only for the customer, proof on completion. */
    @Test
    void aDeliveryIsHandedOverWithItsCodesAndProven() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        Map<String, Object> delivery = Map.of("recipientName", "Tran Thi Nhan", "recipientPhone", "+84 912 345 678",
                "packageDescription", "Ho so giay to", "packageSize", "SMALL", "packageWeightGrams", 800,
                "instructions", "Goi truoc khi den");

        // Delivery details belong to DELIVERY quotes, and DELIVERY quotes need them.
        book(customer, "deliv-" + UUID.randomUUID(), quote(customer, "1.00", ServiceType.DELIVERY), null, null)
                .andExpect(status().isUnprocessableEntity());
        book(customer, "deliv-" + UUID.randomUUID(), quote(customer, "1.00", ServiceType.RIDE), null, delivery)
                .andExpect(status().isUnprocessableEntity());
        book(customer, "deliv-" + UUID.randomUUID(), quote(customer, "1.00", ServiceType.DELIVERY), null,
                Map.of("recipientName", "X", "recipientPhone", "123", "packageDescription", "x",
                        "packageSize", "SMALL", "packageWeightGrams", 800))
                .andExpect(status().isUnprocessableEntity());

        JsonNode booked = data(book(customer, "deliv-" + UUID.randomUUID(),
                quote(customer, "1.00", ServiceType.DELIVERY), null, delivery).andExpect(status().isCreated()));
        String tripId = booked.path("id").asString();
        assertThat(booked.path("delivery").path("recipientPhone").asString()).isEqualTo("+84912345678");
        String pickupCode = booked.path("pickupCode").asString();
        String deliveryCode = booked.path("deliveryCode").asString();
        assertThat(pickupCode).matches("^[0-9]{4}$");
        assertThat(deliveryCode).matches("^[0-9]{4}$");

        // The offer shows the pickup only; nothing about the recipient (BR-013).
        JsonNode offer = awaitOffer(driver);
        assertThat(offer.toString()).doesNotContain("Nhan", "912345678");
        JsonNode accepted = data(perform(post("/api/v1/offers/" + offer.path("id").asString() + "/accept"),
                driverToken(driver)).andExpect(status().isOk()));
        // Assigned: the driver sees whom to deliver to, but never the codes.
        assertThat(accepted.path("delivery").path("recipientName").asString()).isEqualTo("Tran Thi Nhan");
        assertThat(accepted.has("pickupCode")).isFalse();
        assertThat(accepted.has("deliveryCode")).isFalse();
        perform(get("/api/v1/trips/" + tripId), customerToken(UUID.randomUUID())).andExpect(status().isNotFound());

        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", pickupCode))
                .andExpect(status().isOk());

        // Proof of delivery: the recipient's code. A wrong one is refused and counted.
        String wrong = deliveryCode.equals("0000") ? "1111" : "0000";
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(driver), Map.of("code", wrong))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("The delivery code is wrong"));
        assertThat(count("SELECT delivery_code_failures FROM trips WHERE id = ?::uuid", tripId)).isEqualTo(1);
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(driver), Map.of("code", deliveryCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        assertThat(jdbc.queryForObject("SELECT method FROM delivery_proofs WHERE trip_id = ?::uuid", String.class,
                tripId)).isEqualTo("DELIVERY_CODE");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM delivery_proofs")).hasMessageContaining("append-only");

        // Recipient data never leaves trip-service in events.
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(count(
                "SELECT COUNT(*) FROM outbox_events WHERE message_key = ? AND status = 'PENDING'", tripId))
                .isZero());
        List<JsonNode> events = consume(Topics.TRIP_EVENTS, tripId, 6);
        assertThat(events.getLast().path("eventType").asString()).isEqualTo("TripCompleted");
        // Codes as whole JSON values: a bare "7781\"" also matched a UUID ending in ...7781 (CI flake).
        assertThat(events.toString()).doesNotContain("Nhan", "912345678", "\"" + pickupCode + "\"",
                "\"" + deliveryCode + "\"");
    }

    /** Two-way ratings: once per side, after completion, each side sees only its own; staff see both. */
    @Test
    void theCustomerAndTheDriverRateEachOtherOnce() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        String tripId = data(book(customer, "rate-" + UUID.randomUUID(), quote(customer, "1.00"), null)
                .andExpect(status().isCreated())).path("id").asString();

        // Not before the trip is completed.
        perform(get("/api/v1/trips/" + tripId + "/rating"), customerToken(customer))
                .andExpect(jsonPath("$.data.canRate").value(false));
        perform(post("/api/v1/trips/" + tripId + "/rating"), customerToken(customer), Map.of("stars", 5))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRIP_STATE"));

        complete(tripId, customer, driver);

        perform(get("/api/v1/trips/" + tripId + "/rating"), customerToken(customer))
                .andExpect(jsonPath("$.data.canRate").value(true))
                .andExpect(jsonPath("$.data.mine").doesNotExist());
        perform(post("/api/v1/trips/" + tripId + "/rating"), customerToken(customer), Map.of("stars", 6))
                .andExpect(status().isBadRequest());
        perform(post("/api/v1/trips/" + tripId + "/rating"), customerToken(customer),
                Map.of("stars", 2, "comment", "Tai xe den muon"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rateeId").value(driver.toString()));
        // Once per side; strangers and staff cannot rate it.
        perform(post("/api/v1/trips/" + tripId + "/rating"), customerToken(customer), Map.of("stars", 5))
                .andExpect(status().isConflict());
        perform(post("/api/v1/trips/" + tripId + "/rating"), customerToken(UUID.randomUUID()), Map.of("stars", 5))
                .andExpect(status().isNotFound());
        perform(post("/api/v1/trips/" + tripId + "/rating"), staffToken(UUID.randomUUID()), Map.of("stars", 5))
                .andExpect(status().isForbidden());
        perform(post("/api/v1/trips/" + tripId + "/rating"), driverToken(driver), Map.of("stars", 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rateeId").value(customer.toString()));

        // Each side sees what it gave, and its own score.
        perform(get("/api/v1/trips/" + tripId + "/rating"), customerToken(customer))
                .andExpect(jsonPath("$.data.mine.stars").value(2))
                .andExpect(jsonPath("$.data.canRate").value(false));
        perform(get("/api/v1/trips/ratings/me"), driverToken(driver))
                .andExpect(jsonPath("$.data.average").value(2.0))
                .andExpect(jsonPath("$.data.count").value(1))
                .andExpect(jsonPath("$.data.perStars[1]").value(1));
        perform(get("/api/v1/trips/ratings/me"), customerToken(customer))
                .andExpect(jsonPath("$.data.average").value(5.0));

        // Staff: both ratings on the trip, and the driver among the low-rated ones.
        UUID staff = UUID.randomUUID();
        perform(get("/api/v1/admin/trips/" + tripId), staffToken(staff))
                .andExpect(jsonPath("$.data.ratings.length()").value(2));
        perform(get("/api/v1/admin/trips/ratings/drivers?maxAverage=3&minCount=1"), staffToken(staff))
                .andExpect(jsonPath("$.data[?(@.driverId == '" + driver + "')].average").value(2.0));
        perform(get("/api/v1/admin/trips/ratings/drivers"), customerToken(customer))
                .andExpect(status().isForbidden());
        assertThatThrownBy(() -> jdbc.update("DELETE FROM trip_ratings")).hasMessageContaining("append-only");
    }

    /** Cash on delivery: shown on the offer, confirmed at the door, reconciled by finance. */
    @Test
    void cashOnDeliveryIsConfirmedAtTheDoorAndReconciledByFinance() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        Map<String, Object> delivery = Map.of("recipientName", "Tran Thi Nhan", "recipientPhone", "0912345678",
                "packageDescription", "Ao so mi", "packageSize", "SMALL", "packageWeightGrams", 500,
                "codAmount", 250_000);

        book(customer, "cod-" + UUID.randomUUID(), quote(customer, "1.00", ServiceType.DELIVERY), null,
                Map.of("recipientName", "A", "recipientPhone", "0912345678", "packageDescription", "x",
                        "packageSize", "SMALL", "packageWeightGrams", 500, "codAmount", 20_000_001))
                .andExpect(status().isUnprocessableEntity());
        JsonNode booked = data(book(customer, "cod-" + UUID.randomUUID(),
                quote(customer, "1.00", ServiceType.DELIVERY), null, delivery).andExpect(status().isCreated()));
        String tripId = booked.path("id").asString();
        assertThat(booked.path("delivery").path("codAmount").asLong()).isEqualTo(250_000);

        // The driver knows about the cash before taking the trip.
        JsonNode offer = awaitOffer(driver);
        assertThat(offer.path("codAmount").asLong()).isEqualTo(250_000);
        perform(post("/api/v1/offers/" + offer.path("id").asString() + "/accept"), driverToken(driver))
                .andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver),
                Map.of("code", booked.path("pickupCode").asString())).andExpect(status().isOk());

        // Without confirming the cash, the right code is refused and not counted as a wrong entry.
        String deliveryCode = booked.path("deliveryCode").asString();
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(driver), Map.of("code", deliveryCode))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("Confirm the cash on delivery was collected before completing"));
        assertThat(count("SELECT delivery_code_failures FROM trips WHERE id = ?::uuid", tripId)).isZero();
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(driver),
                Map.of("code", deliveryCode, "codCollected", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // Finance: the driver holds the cash until it is marked remitted, once, on the record.
        UUID finance = UUID.randomUUID();
        perform(get("/api/v1/admin/trips/cod/outstanding"), financeToken(finance))
                .andExpect(jsonPath("$.data[?(@.driverId == '" + driver + "')].amount").value(250_000));
        perform(get("/api/v1/admin/trips/cod?status=OUTSTANDING&driverId=" + driver), financeToken(finance))
                .andExpect(jsonPath("$.data[0].tripId").value(tripId));
        perform(get("/api/v1/admin/trips/cod"), staffToken(finance)).andExpect(status().isForbidden());
        perform(post("/api/v1/admin/trips/cod/" + tripId + "/remit"), financeToken(finance),
                Map.of("note", "Nop tai van phong"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remittedBy").value(finance.toString()));
        perform(post("/api/v1/admin/trips/cod/" + tripId + "/remit"), financeToken(UUID.randomUUID()),
                Map.of("note", "again"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remittedBy").value(finance.toString()));
        perform(get("/api/v1/admin/trips/cod/outstanding"), financeToken(finance))
                .andExpect(jsonPath("$.data[?(@.driverId == '" + driver + "')]").isEmpty());
        assertThat(count("SELECT COUNT(*) FROM audit_records WHERE action = 'COD_REMITTED' AND target_id = ?",
                tripId)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM cod_collections")).hasMessageContaining("never deleted");
    }

    /** Takes a booked ride through acceptance, pickup (with the code) and completion. */
    private void complete(String tripId, UUID customer, UUID driver) throws Exception {
        JsonNode offer = awaitOffer(driver);
        perform(post("/api/v1/offers/" + offer.path("id").asString() + "/accept"), driverToken(driver))
                .andExpect(status().isOk());
        String pickupCode = data(perform(get("/api/v1/trips/" + tripId), customerToken(customer)))
                .path("pickupCode").asString();
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", pickupCode))
                .andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/complete"), driverToken(driver)).andExpect(status().isOk());
    }

    /** Dashboards: today's numbers move with a completed trip; the driver sees their week. */
    @Test
    void theDashboardsCountCompletedTrips() throws Exception {
        UUID staff = UUID.randomUUID();
        JsonNode before = data(perform(get("/api/v1/admin/trips/stats").param("days", "7"), staffToken(staff))
                .andExpect(status().isOk()));
        assertThat(before.path("daily").size()).isEqualTo(7);
        assertThat(before.path("hourly").size()).isEqualTo(24);

        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        JsonNode booked = data(book(customer, "stats-" + UUID.randomUUID(), quote(customer, "1.00"), null)
                .andExpect(status().isCreated()));
        long fare = booked.path("fare").path("quotedFare").asLong();
        complete(booked.path("id").asString(), customer, driver);

        JsonNode after = data(perform(get("/api/v1/admin/trips/stats").param("days", "7"), financeToken(staff))
                .andExpect(status().isOk()));
        JsonNode today = after.path("daily").path(6);
        JsonNode todayBefore = before.path("daily").path(6);
        assertThat(today.path("completed").asLong() - todayBefore.path("completed").asLong()).isEqualTo(1);
        assertThat(today.path("rides").asLong() - todayBefore.path("rides").asLong()).isEqualTo(1);
        assertThat(today.path("fares").asLong() - todayBefore.path("fares").asLong()).isEqualTo(fare);
        assertThat(after.path("totals").path("created").asLong() - before.path("totals").path("created").asLong())
                .isEqualTo(1);

        JsonNode weeks = data(perform(get("/api/v1/trips/stats/me").param("weeks", "8"), driverToken(driver))
                .andExpect(status().isOk()));
        assertThat(weeks.size()).isEqualTo(8);
        assertThat(weeks.path(7).path("trips").asLong()).isEqualTo(1);
        assertThat(weeks.path(7).path("fares").asLong()).isEqualTo(fare);
        assertThat(weeks.path(0).path("trips").asLong()).isZero();

        perform(get("/api/v1/admin/trips/stats").param("from", "2026-01-01").param("to", "2026-12-31"),
                staffToken(staff)).andExpect(status().isUnprocessableEntity());
        perform(get("/api/v1/admin/trips/stats"), customerToken(customer)).andExpect(status().isForbidden());
        perform(get("/api/v1/trips/stats/me"), customerToken(customer)).andExpect(status().isForbidden());
    }

    /** FR-CAN: the fee is shown before cancelling; only to someone who may cancel the trip now. */
    @Test
    void theCancellationFeeIsShownBeforeCancelling() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        String tripId = data(createTrip(customer, "fee-" + UUID.randomUUID()).andExpect(status().isCreated()))
                .path("id").asString();
        perform(post("/api/v1/offers/" + awaitOffer(driver).path("id").asString() + "/accept"), driverToken(driver))
                .andExpect(status().isOk());
        when(pricing.cancellationFee(any(), any(), any(), any(), any(), any())).thenReturn(
                new PricingClient.CancellationFee("LATE_CANCELLATION", 10_000, "VND", 1, null));

        perform(get("/api/v1/trips/" + tripId + "/cancellation-fee").param("reason", "CHANGED_MIND"),
                customerToken(customer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.decision").value("LATE_CANCELLATION"))
                .andExpect(jsonPath("$.data.fee").value(10_000));
        verify(pricing).cancellationFee(eq(ServiceType.RIDE), eq("CUSTOMER"), eq("ACCEPTED"), eq("CHANGED_MIND"),
                org.mockito.ArgumentMatchers.notNull(), eq(27_000L));
        perform(get("/api/v1/trips/" + tripId + "/cancellation-fee").param("reason", "CHANGED_MIND"),
                customerToken(UUID.randomUUID())).andExpect(status().isNotFound());

        // In the trip the customer can no longer cancel: no fee to show.
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(driver)).andExpect(status().isOk());
        String code = data(perform(get("/api/v1/trips/" + tripId), customerToken(customer))).path("pickupCode")
                .asString();
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", code))
                .andExpect(status().isOk());
        perform(get("/api/v1/trips/" + tripId + "/cancellation-fee").param("reason", "CHANGED_MIND"),
                customerToken(customer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRIP_STATE"));
    }

    /** README §3: support staff look trips up (audited) and cancel by exception with a note (BR-014). */
    @Test
    void staffLookTripsUpAndCancelByExceptionOnTheRecord() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        UUID staff = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        String tripId = data(createTrip(customer, "staff-" + UUID.randomUUID()).andExpect(status().isCreated()))
                .path("id").asString();
        perform(post("/api/v1/offers/" + awaitOffer(driver).path("id").asString() + "/accept"), driverToken(driver))
                .andExpect(status().isOk());

        perform(get("/api/v1/admin/trips").param("customerId", customer.toString()), staffToken(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(tripId));
        perform(get("/api/v1/admin/trips").param("customerId", customer.toString()).param("status", "COMPLETED"),
                staffToken(staff))
                .andExpect(jsonPath("$.data.items.length()").value(0));
        perform(get("/api/v1/admin/trips").param("driverId", driver.toString())
                        .param("createdFrom", Instant.now().minusSeconds(3600).toString()), staffToken(staff))
                .andExpect(jsonPath("$.data.items[0].id").value(tripId));
        perform(get("/api/v1/admin/trips"), customerToken(customer)).andExpect(status().isForbidden());

        perform(get("/api/v1/admin/trips/" + tripId), staffToken(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trip.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.trip.pickupCode").doesNotExist())
                .andExpect(jsonPath("$.data.history.length()").value(3))
                .andExpect(jsonPath("$.data.offers[0].driverId").value(driver.toString()))
                .andExpect(jsonPath("$.data.offers[0].status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.pickupCodeFailures").value(0));
        assertThat(count("SELECT COUNT(*) FROM audit_records WHERE action = 'TRIP_VIEWED' AND target_id = ?",
                tripId)).isEqualTo(1);

        // An exception needs a reason in words; the note stays on the trip, not in the audit delta.
        perform(post("/api/v1/trips/" + tripId + "/cancel"), staffToken(staff), Map.of("reason", "SAFETY_CONCERN"))
                .andExpect(status().isUnprocessableEntity());
        perform(post("/api/v1/trips/" + tripId + "/cancel"), staffToken(staff),
                Map.of("reason", "SAFETY_CONCERN", "note", "Customer reported a safety issue by phone"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("STAFF"));
        String delta = jdbc.queryForObject("SELECT delta::text FROM audit_records WHERE action = "
                + "'TRIP_CANCELLED_BY_STAFF' AND target_id = ? AND actor_id = ?", String.class, tripId, staff);
        assertThat(delta).contains("\"fromStatus\": \"ACCEPTED\"").contains("SAFETY_CONCERN")
                .doesNotContain("phone");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_records")).hasMessageContaining("append-only");
    }

    /** README §6: a code locked by wrong entries is unlocked by support with a note, then works again. */
    @Test
    void supportUnlocksALockedPickupCode() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        UUID staff = UUID.randomUUID();
        candidates(new DriverCandidate(driver, 300, 100));
        String tripId = data(createTrip(customer, "unlock-" + UUID.randomUUID()).andExpect(status().isCreated()))
                .path("id").asString();
        perform(post("/api/v1/offers/" + awaitOffer(driver).path("id").asString() + "/accept"), driverToken(driver))
                .andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/start-pickup"), driverToken(driver)).andExpect(status().isOk());
        perform(post("/api/v1/trips/" + tripId + "/arrive"), driverToken(driver)).andExpect(status().isOk());
        String code = data(perform(get("/api/v1/trips/" + tripId), customerToken(customer))).path("pickupCode")
                .asString();
        String wrong = code.equals("0000") ? "1111" : "0000";
        String unlocks = "/api/v1/admin/trips/" + tripId + "/code-unlocks";
        String note = "Customer confirmed the code by phone";

        // Nothing to unlock yet.
        perform(post(unlocks), staffToken(staff), Map.of("code", "PICKUP", "note", note))
                .andExpect(status().isUnprocessableEntity());
        for (int i = 0; i < 5; i++) {
            perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", wrong))
                    .andExpect(status().isUnprocessableEntity());
        }
        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", code))
                .andExpect(jsonPath("$.message").value("Too many wrong pickup codes; contact support"));

        perform(post(unlocks), customerToken(customer), Map.of("code", "PICKUP", "note", note))
                .andExpect(status().isForbidden());
        perform(post(unlocks), staffToken(staff), Map.of("code", "PICKUP", "note", "ok"))
                .andExpect(status().isUnprocessableEntity());
        perform(post(unlocks), staffToken(staff), Map.of("code", "PICKUP", "note", note))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pickupCodeFailures").value(0))
                .andExpect(jsonPath("$.data.codeMaxAttempts").value(5))
                .andExpect(jsonPath("$.data.codeUnlocks[0].code").value("PICKUP"))
                .andExpect(jsonPath("$.data.codeUnlocks[0].failuresBefore").value(5))
                .andExpect(jsonPath("$.data.codeUnlocks[0].note").value(note))
                .andExpect(jsonPath("$.data.codeUnlocks[0].staffId").value(staff.toString()));
        String delta = jdbc.queryForObject("SELECT delta::text FROM audit_records WHERE action = "
                + "'TRIP_CODE_UNLOCKED' AND target_id = ? AND actor_id = ?", String.class, tripId, staff);
        assertThat(delta).contains("\"code\": \"PICKUP\"").doesNotContain("phone");

        perform(post("/api/v1/trips/" + tripId + "/start"), driverToken(driver), Map.of("code", code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_TRIP"));
        perform(post(unlocks), staffToken(staff), Map.of("code", "PICKUP", "note", note))
                .andExpect(status().isConflict());
        assertThatThrownBy(() -> jdbc.update("DELETE FROM handover_code_unlocks")).hasMessageContaining("append-only");
    }

    // ---- helpers --------------------------------------------------------------------------------

    /** Stubs pricing-service: a valid quote for {@code customer} from PICKUP to DROPOFF. */
    private UUID quote(UUID customer, String surge) {
        return quote(customer, surge, ServiceType.RIDE);
    }

    private UUID quote(UUID customer, String surge, ServiceType service) {
        UUID quoteId = UUID.randomUUID();
        Stop pickup = new Stop((Double) PICKUP.get("latitude"), (Double) PICKUP.get("longitude"),
                (String) PICKUP.get("address"));
        Stop dropoff = new Stop((Double) DROPOFF.get("latitude"), (Double) DROPOFF.get("longitude"),
                (String) DROPOFF.get("address"));
        when(pricing.validQuote(eq(quoteId), eq(customer))).thenReturn(new PricingClient.Quote(quoteId,
                service, pickup, dropoff,
                new FareSnapshot(quoteId, 27_000L, "VND", new BigDecimal(surge), 1, 2_764, 452)));
        return quoteId;
    }

    private ResultActions book(UUID customer, String key, UUID quoteId, String acceptedSurge) throws Exception {
        return book(customer, key, quoteId, acceptedSurge, null);
    }

    private ResultActions book(UUID customer, String key, UUID quoteId, String acceptedSurge,
                               Map<String, Object> delivery) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("quoteId", quoteId.toString());
        if (delivery != null) {
            body.put("delivery", delivery);
        }
        if (acceptedSurge != null) {
            body.put("acceptedSurgeMultiplier", new BigDecimal(acceptedSurge));
        }
        return mvc.perform(post("/api/v1/trips").with(customerToken(customer))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private void candidates(DriverCandidate... drivers) {
        when(location.nearby(any(), any(), anyInt(), anyInt())).thenReturn(List.of(drivers));
    }

    private ResultActions createTrip(UUID customer, String key) throws Exception {
        return book(customer, key, quote(customer, "1.00"), null);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, RequestPostProcessor token)
            throws Exception {
        return mvc.perform(request.with(token));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, RequestPostProcessor token,
                                  Object body) throws Exception {
        return mvc.perform(request.with(token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode awaitOffer(UUID driver) {
        List<JsonNode> found = new ArrayList<>();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            found.clear();
            pendingOffers(driver).forEach(found::add);
            assertThat(found).hasSize(1);
        });
        return found.getFirst();
    }

    private JsonNode pendingOffers(UUID driver) throws Exception {
        return data(perform(get("/api/v1/offers"), driverToken(driver)));
    }

    private int count(String sql, String key) {
        Integer value = jdbc.queryForObject(sql.replace("trip_id = ?", "trip_id = ?::uuid"), Integer.class, key);
        return value == null ? 0 : value;
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }

    private static <T> List<T> concurrently(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    private static RequestPostProcessor customerToken(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }

    private static RequestPostProcessor staffToken(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_SUPPORT_STAFF"));
    }

    private static RequestPostProcessor financeToken(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_FINANCE_STAFF"));
    }

    private static RequestPostProcessor driverToken(UUID id) {
        return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_DRIVER"));
    }

    private List<JsonNode> consume(String topic, String key, int expected) throws Exception {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        List<JsonNode> events = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer =
                     new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + 15_000;
            while (events.size() < expected && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(record.key())) {
                        events.add(json.readTree(record.value()));
                    }
                }
            }
        }
        return events;
    }
}
