package com.rhl.trip.application;

import com.rhl.trip.domain.ActorType;
import com.rhl.trip.domain.CancelReason;
import com.rhl.trip.domain.DeliveryDetails;
import com.rhl.trip.domain.DriverOffer;
import com.rhl.trip.domain.FareSnapshot;
import com.rhl.trip.domain.OfferStatus;
import com.rhl.trip.domain.PackageSize;
import com.rhl.trip.domain.ServiceType;
import com.rhl.trip.domain.Stop;
import com.rhl.trip.domain.Trip;
import com.rhl.trip.domain.TripStatus;
import com.rhl.trip.domain.TripStatusChange;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response bodies. Built inside the transaction so no entity escapes to the web layer. */
public final class TripViews {

    private TripViews() {
    }

    /**
     * {@code version} lets clients drop stale realtime updates after a REST snapshot (FR-RT, UC-07).
     * {@code fare} is the booked price (quote snapshot); {@code null} for trips booked before quotes.
     */
    public record TripView(UUID id, UUID customerId, UUID driverId, ServiceType serviceType, TripStatus status,
                           Stop pickup, Stop dropoff, FareSnapshot fare, Instant matchingDeadline,
                           CancelReason cancelReason, ActorType cancelledBy, Instant createdAt, Instant acceptedAt,
                           Instant completedAt, Instant cancelledAt, long version, DeliveryView delivery,
                           String pickupCode, String deliveryCode) {

        /** Without delivery details or codes: lists and system contexts. */
        static TripView of(Trip t) {
            return of(t, null, ActorType.SYSTEM);
        }

        /**
         * Recipient details for the trip's participants and staff (UC-05); the handover codes for
         * the customer only, who hands them to the driver and the recipient.
         */
        static TripView of(Trip t, DeliveryDetails delivery, ActorType viewer) {
            boolean customer = viewer == ActorType.CUSTOMER;
            return new TripView(t.getId(), t.getCustomerId(), t.getDriverId(), t.getServiceType(), t.getStatus(),
                    t.getPickup(), t.getDropoff(), t.getFare(), t.getMatchingDeadline(), t.getCancelReason(),
                    t.getCancelledBy(), t.getCreatedAt(), t.getAcceptedAt(), t.getCompletedAt(), t.getCancelledAt(),
                    t.getVersion(), viewer == ActorType.SYSTEM ? null : DeliveryView.of(delivery),
                    customer ? t.getPickupCode() : null, customer ? t.getDeliveryCode() : null);
        }
    }

    /** @param codAmount cash the driver collects from the recipient (VND), 0 when none */
    public record DeliveryView(String recipientName, String recipientPhone, String packageDescription,
                               PackageSize packageSize, int packageWeightGrams, String instructions,
                               long codAmount) {

        static DeliveryView of(DeliveryDetails d) {
            return d == null ? null : new DeliveryView(d.getRecipientName(), d.getRecipientPhone(),
                    d.getPackageDescription(), d.getPackageSize(), d.getPackageWeightGrams(), d.getInstructions(),
                    d.getCodAmount());
        }
    }

    /**
     * What a driver sees of an offer: the pickup only, never the drop-off or the customer (BR-013).
     * {@code codAmount} is the cash to collect at the door, so the driver can decide before taking
     * the trip; {@code null} when there is none.
     */
    public record OfferView(UUID id, UUID tripId, OfferStatus status, ServiceType serviceType, Stop pickup,
                            int estimatedPickupDistanceMeters, Instant createdAt, Instant expiresAt,
                            Long codAmount) {

        static OfferView of(DriverOffer o, Trip t, DeliveryDetails delivery) {
            Long cod = delivery == null || delivery.getCodAmount() == 0 ? null : delivery.getCodAmount();
            return new OfferView(o.getId(), o.getTripId(), o.getStatus(), t.getServiceType(), t.getPickup(),
                    o.getPickupDistanceMeters(), o.getCreatedAt(), o.getExpiresAt(), cod);
        }
    }

    public record StatusChangeView(TripStatus fromStatus, TripStatus toStatus, ActorType actorType, String reason,
                                   Instant occurredAt) {

        static StatusChangeView of(TripStatusChange c) {
            return new StatusChangeView(c.getFromStatus(), c.getToStatus(), c.getActorType(), c.getReason(),
                    c.getOccurredAt());
        }
    }

    /** @param nextBefore pass as {@code before} to get the next page; {@code null} on the last page */
    public record TripPage(List<TripView> items, UUID nextBefore) {
    }
}
