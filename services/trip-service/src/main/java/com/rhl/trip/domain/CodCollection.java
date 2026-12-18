package com.rhl.trip.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Cash on delivery the driver collected from a recipient and owes the platform until finance
 * marks it remitted. Not a wallet: only a record of cash in hand (README §2 keeps wallets out).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "cod_collections")
public class CodCollection {

    public static final int MAX_NOTE = 300;

    @Id
    @Column(name = "trip_id")
    private UUID tripId;

    @Column(name = "driver_id", nullable = false)
    private UUID driverId;

    @Column(nullable = false)
    private long amount;

    @Column(name = "collected_at", nullable = false)
    private Instant collectedAt;

    @Column(name = "remitted_at")
    private Instant remittedAt;

    @Column(name = "remitted_by")
    private UUID remittedBy;

    @Column(name = "remit_note")
    private String remitNote;

    @Version
    private long version;

    public static CodCollection collected(UUID tripId, UUID driverId, long amount, Instant now) {
        if (amount <= 0) {
            throw DomainException.rule("A COD collection needs an amount");
        }
        CodCollection collection = new CodCollection();
        collection.tripId = tripId;
        collection.driverId = driverId;
        collection.amount = amount;
        collection.collectedAt = now;
        return collection;
    }

    public boolean isRemitted() {
        return remittedAt != null;
    }

    /**
     * The driver handed the cash over. Idempotent: marking it again changes nothing.
     *
     * @return {@code false} when it was already remitted
     */
    public boolean remit(UUID staffId, String note, Instant now) {
        if (isRemitted()) {
            return false;
        }
        String text = note == null || note.isBlank() ? null : note.strip();
        if (text != null && text.length() > MAX_NOTE) {
            throw DomainException.rule("The note is at most " + MAX_NOTE + " characters");
        }
        remittedAt = now;
        remittedBy = staffId;
        remitNote = text;
        return true;
    }
}
