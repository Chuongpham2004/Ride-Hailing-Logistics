package com.rhl.trip.application;

import com.rhl.common.id.UuidV7;
import com.rhl.common.security.CurrentUser;
import com.rhl.common.security.Role;
import com.rhl.common.web.ApiException;
import com.rhl.common.web.ErrorCode;
import com.rhl.trip.TripServiceProperties;
import com.rhl.trip.domain.Actor;
import com.rhl.trip.domain.ActorType;
import com.rhl.trip.domain.CancelReason;
import com.rhl.trip.domain.CodCollection;
import com.rhl.trip.domain.DeliveryDetails;
import com.rhl.trip.domain.DeliveryProof;
import com.rhl.trip.domain.DomainException;
import com.rhl.trip.domain.HandoverCodes;
import com.rhl.trip.domain.MatchingPolicy;
import com.rhl.trip.domain.PackageSize;
import com.rhl.trip.domain.ServiceType;
import com.rhl.trip.domain.Transition;
import com.rhl.trip.domain.Trip;
import com.rhl.trip.domain.TripStatus;
import com.rhl.trip.domain.TripStateMachine;
import com.rhl.trip.domain.TripStatusChange;
import com.rhl.trip.infrastructure.client.LocationClient;
import com.rhl.trip.infrastructure.client.PricingClient;
import com.rhl.trip.infrastructure.persistence.CodCollectionRepository;
import com.rhl.trip.infrastructure.persistence.DeliveryDetailsRepository;
import com.rhl.trip.infrastructure.persistence.DeliveryProofRepository;
import com.rhl.trip.infrastructure.persistence.DriverOfferRepository;
import com.rhl.trip.infrastructure.persistence.IdempotencyKeyRepository;
import com.rhl.trip.infrastructure.persistence.TripRepository;
import com.rhl.trip.infrastructure.persistence.TripStatusChangeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Trip use cases for customers, assigned drivers and staff (FR-TRIP, FR-CAN). */
@Service
@RequiredArgsConstructor
public class TripService {

    /** Staff who may look up and cancel any trip (README §3); cancellations are recorded with the actor. */
    private static final Role[] STAFF = {Role.SUPPORT_STAFF, Role.ADMINISTRATOR};
    /** Staff cancellations are exceptions: they say why, in more than a word (BR-014). */
    static final int MIN_STAFF_NOTE = 10;

    private final TripRepository trips;
    private final DriverOfferRepository offers;
    private final TripStatusChangeRepository history;
    private final IdempotencyKeyRepository idempotencyKeys;
    private final TripEventPublisher events;
    private final ApplicationEventPublisher afterCommit;
    private final MatchingPolicy policy;
    private final PricingClient pricing;
    private final LocationClient location;
    private final DeliveryDetailsRepository deliveries;
    private final DeliveryProofRepository proofs;
    private final CodCollectionRepository codCollections;
    private final TripServiceProperties properties;
    private final AuditLog audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    /**
     * @param acceptedSurgeMultiplier the surge the customer confirmed (BR-006), {@code null} if none shown
     * @param delivery                required for DELIVERY quotes, refused for RIDE
     */
    public record CreateCommand(UUID quoteId, BigDecimal acceptedSurgeMultiplier, DeliveryCommand delivery) {
    }

    /** @param codAmount cash the driver collects from the recipient (VND), 0 for none */
    public record DeliveryCommand(String recipientName, String recipientPhone, String packageDescription,
                                  PackageSize packageSize, int packageWeightGrams, String instructions,
                                  long codAmount) {
    }

    /**
     * Creates the trip from a quote and starts matching (FR-TRIP-001). Route, service and price
     * all come from the quote, never from the client (BR-005, BR-007); a quote buys one trip.
     * The same key with the same request returns the trip created the first time, even after
     * the quote expired; with a different request it is refused.
     */
    public TripViews.TripView create(UUID customerId, String idempotencyKey, String requestHash,
                                     CreateCommand command) {
        String scope = "trip.create:" + customerId;
        Optional<TripViews.TripView> replay = tx.execute(status -> replay(scope, idempotencyKey, requestHash));
        if (replay != null && replay.isPresent()) {
            return replay.get();
        }
        // Remote call outside any transaction; the claim below settles races between retries.
        PricingClient.Quote quote = pricing.validQuote(command.quoteId(), customerId);
        quote.fare().requireSurgeConsent(command.acceptedSurgeMultiplier());
        if ((quote.serviceType() == ServiceType.DELIVERY) != (command.delivery() != null)) {
            throw DomainException.rule(quote.serviceType() == ServiceType.DELIVERY
                    ? "A delivery needs the recipient and package details"
                    : "Only deliveries take recipient and package details");
        }
        return tx.execute(status -> book(scope, idempotencyKey, requestHash, customerId, quote,
                command.delivery()));
    }

    private Optional<TripViews.TripView> replay(String scope, String idempotencyKey, String requestHash) {
        return idempotencyKeys.find(scope, idempotencyKey).map(entry -> {
            if (!entry.requestHash().equals(requestHash)) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was already used for a different request");
            }
            return TripViews.TripView.of(trips.findById(entry.resourceId()).orElseThrow(),
                    deliveries.findById(entry.resourceId()).orElse(null), ActorType.CUSTOMER);
        });
    }

    private TripViews.TripView book(String scope, String idempotencyKey, String requestHash, UUID customerId,
                                    PricingClient.Quote quote, DeliveryCommand deliveryCommand) {
        Instant now = clock.instant();
        UUID tripId = UuidV7.random();
        if (!idempotencyKeys.claim(scope, idempotencyKey, requestHash, tripId, now)) {
            // A concurrent retry with the same key committed first.
            return replay(scope, idempotencyKey, requestHash).orElseThrow();
        }
        // The partial unique indexes enforce both of these too, for requests racing with different keys.
        if (trips.hasActiveTrip(customerId)) {
            throw DomainException.rule("You already have an active trip");
        }
        if (trips.isQuoteUsed(quote.id())) {
            throw ApiException.conflict("This quote was already used for a trip; ask for a new one");
        }

        TripServiceProperties.Codes codes = properties.codes();
        boolean delivery = quote.serviceType() == ServiceType.DELIVERY;
        Trip trip = Trip.create(tripId, customerId, quote.serviceType(), quote.pickup(), quote.dropoff(),
                quote.fare(), policy,
                codes.pickupRequired().contains(quote.serviceType()) ? HandoverCodes.generate(codes.length()) : null,
                delivery ? HandoverCodes.generate(codes.length()) : null, now);
        DeliveryDetails details = delivery ? DeliveryDetails.of(tripId, deliveryCommand.recipientName(),
                deliveryCommand.recipientPhone(), deliveryCommand.packageDescription(), deliveryCommand.packageSize(),
                deliveryCommand.packageWeightGrams(), deliveryCommand.instructions(),
                properties.delivery().maxWeightGrams(), deliveryCommand.codAmount(),
                properties.delivery().maxCodAmount(), now) : null;
        Transition created = new Transition(tripId, null, TripStatus.CREATED, Actor.customer(customerId), null, now);
        Transition matching = trip.startMatching(now);
        trips.saveAndFlush(trip);
        if (details != null) {
            deliveries.save(details);
        }
        history.save(TripStatusChange.of(created));
        history.save(TripStatusChange.of(matching));
        events.requested(trip, now);
        afterCommit.publishEvent(new AfterCommit.Dispatch(tripId));
        return TripViews.TripView.of(trip, details, ActorType.CUSTOMER);
    }

    @Transactional(readOnly = true)
    public TripViews.TripView get(CurrentUser user, UUID tripId) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        return view(trip, actorFor(user, trip).type());
    }

    @Transactional(readOnly = true)
    public List<TripViews.StatusChangeView> history(CurrentUser user, UUID tripId) {
        visible(user, tripId);
        return history.findByTripIdOrderByIdAsc(tripId).stream().map(TripViews.StatusChangeView::of).toList();
    }

    /** The caller's own trips, newest first: as a driver if they hold that role, otherwise as a customer. */
    @Transactional(readOnly = true)
    public TripViews.TripPage mine(CurrentUser user, UUID before, int limit) {
        boolean driver = user.has(Role.DRIVER);
        List<Trip> page;
        if (driver) {
            page = before == null ? trips.findDriverPage(user.id(), limit) : trips.findDriverPage(user.id(), before, limit);
        } else {
            page = before == null ? trips.findCustomerPage(user.id(), limit)
                    : trips.findCustomerPage(user.id(), before, limit);
        }
        UUID next = page.size() == limit ? page.getLast().getId() : null;
        return new TripViews.TripPage(page.stream().map(TripViews.TripView::of).toList(), next);
    }

    /**
     * What cancelling now would cost the customer (FR-CAN: shown before confirming), decided by
     * pricing-service with the rule in force. Only for someone who may cancel the trip now.
     */
    @Transactional(readOnly = true)
    public PricingClient.CancellationFee cancellationFee(CurrentUser user, UUID tripId, CancelReason reason) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        Actor actor = actorFor(user, trip);
        TripStateMachine.check(trip.getStatus(), TripStatus.CANCELLED, actor.type());
        return pricing.cancellationFee(trip.getServiceType(), actor.type().name(), trip.getStatus().name(),
                reason.name(), trip.getAcceptedAt(), trip.getFare() == null ? null : trip.getFare().quotedFare());
    }

    /**
     * Cancels on behalf of the customer, the assigned driver or staff (FR-CAN). Repeating a
     * cancellation returns the cancelled trip without a second event (idempotent). A staff
     * cancellation is the exception process (README §6): it needs a note and is audited.
     */
    @Transactional
    public TripViews.TripView cancel(CurrentUser user, UUID tripId, CancelReason reason, String note) {
        Trip trip = trips.findByIdForUpdate(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        Actor actor = actorFor(user, trip);
        if (trip.getStatus() == TripStatus.CANCELLED) {
            return view(trip, actor.type());
        }
        if (actor.type() == ActorType.STAFF && (note == null || note.strip().length() < MIN_STAFF_NOTE)) {
            throw DomainException.rule("A staff cancellation needs a note of at least " + MIN_STAFF_NOTE
                    + " characters");
        }
        Instant now = clock.instant();
        TripStatus from = trip.getStatus();
        Transition transition = trip.cancel(actor, reason, note, now);
        if (actor.type() == ActorType.STAFF) {
            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("fromStatus", from.name());
            delta.put("reason", reason.name());
            delta.put("serviceType", trip.getServiceType().name());
            if (trip.getDriverId() != null) {
                delta.put("driverId", trip.getDriverId().toString());
            }
            audit.record(actor.id(), "TRIP_CANCELLED_BY_STAFF", "TRIP", tripId, "SUCCESS", delta);
        }
        offers.findPendingByTripIdForUpdate(tripId).ifPresent(offer -> {
            offer.withdraw(now);
            offers.saveAndFlush(offer);
            events.offerCancelled(offer, "TRIP_CANCELLED");
            afterCommit.publishEvent(new AfterCommit.ReleaseHold(offer.getDriverId(), offer.getId()));
        });
        record(trip, transition);
        return view(trip, actor.type());
    }

    /**
     * PICKING_UP → ARRIVED → IN_TRIP → COMPLETED by the assigned driver. Repeating the step the
     * trip is already in returns it unchanged, so a retried completion never publishes a second
     * {@code TripCompleted} (BR-009). Starting checks the pickup code, completing a delivery the
     * delivery code; a wrong code is counted and kept although the step is refused, hence no
     * rollback for domain errors (nothing else changes before they are thrown).
     *
     * @param code what the driver entered, {@code null} for steps that need none
     */
    @Transactional(noRollbackFor = DomainException.class)
    /**
     * @param codCollected the driver confirms collecting the cash on delivery; required to complete
     *                     a delivery that has COD, checked before the delivery code so a missing
     *                     confirmation never counts as a wrong code
     */
    public TripViews.TripView advance(UUID driverId, UUID tripId, TripStatus target, String code,
                                      boolean codCollected) {
        Trip trip = trips.findByIdForUpdate(tripId)
                .filter(t -> t.isAssignedTo(driverId))
                .orElseThrow(() -> ApiException.notFound("Trip"));
        if (trip.getStatus() == target) {
            return view(trip, ActorType.DRIVER);
        }
        Instant now = clock.instant();
        long cod = target == TripStatus.COMPLETED && trip.getServiceType() == ServiceType.DELIVERY
                ? deliveries.findById(tripId).map(DeliveryDetails::getCodAmount).orElse(0L) : 0L;
        if (cod > 0 && !codCollected) {
            throw DomainException.rule("Confirm the cash on delivery was collected before completing");
        }
        Transition transition = trip.advance(target, driverId, code, properties.codes().maxAttempts(), now);
        if (target == TripStatus.COMPLETED && trip.getServiceType() == ServiceType.DELIVERY) {
            proofs.save(DeliveryProof.byCode(tripId, driverId, now));
        }
        if (cod > 0) {
            codCollections.save(CodCollection.collected(tripId, driverId, cod, now));
        }
        if (target == TripStatus.COMPLETED) {
            // Where the trip really ended; unknown (location-service down or no recent report)
            // never stops the completion.
            location.current(driverId).ifPresent(p -> trip.recordCompletionPoint(p.latitude(), p.longitude()));
        }
        record(trip, transition);
        return view(trip, ActorType.DRIVER);
    }

    /** The trip as {@code viewer} may see it: delivery details for participants, codes for the customer. */
    TripViews.TripView view(Trip trip, ActorType viewer) {
        DeliveryDetails details = trip.getServiceType() == ServiceType.DELIVERY
                ? deliveries.findById(trip.getId()).orElse(null) : null;
        return TripViews.TripView.of(trip, details, viewer);
    }

    private void record(Trip trip, Transition transition) {
        trips.saveAndFlush(trip);
        history.save(TripStatusChange.of(transition));
        events.transitioned(trip, transition);
    }

    /** 404 rather than 403 for trips the caller has nothing to do with, so IDs cannot be probed. */
    private Trip visible(CurrentUser user, UUID tripId) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> ApiException.notFound("Trip"));
        actorFor(user, trip);
        return trip;
    }

    static Actor actorFor(CurrentUser user, Trip trip) {
        if (trip.getCustomerId().equals(user.id())) {
            return Actor.customer(user.id());
        }
        if (trip.isAssignedTo(user.id())) {
            return Actor.driver(user.id());
        }
        if (user.hasAny(STAFF)) {
            return Actor.staff(user.id());
        }
        throw ApiException.notFound("Trip");
    }
}
