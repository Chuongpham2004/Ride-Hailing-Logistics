package com.rhl.trip.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cash on delivery: the amount booked, the cash the driver collected and finance's reconciliation. */
class CodCollectionTest {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");

    @Test
    void theBookingTakesACodAmountWithinTheLimit() {
        UUID trip = UUID.randomUUID();
        DeliveryDetails details = DeliveryDetails.of(trip, "Tran Thi Nhan", "0912345678", "Ao so mi",
                PackageSize.SMALL, 500, null, 20_000, 250_000, 20_000_000, NOW);

        assertThat(details.getCodAmount()).isEqualTo(250_000);
        assertThat(DeliveryDetails.of(trip, "A", "0912345678", "x", PackageSize.SMALL, 500, null, 20_000, NOW)
                .getCodAmount()).isZero();
        assertThatThrownBy(() -> DeliveryDetails.of(trip, "A", "0912345678", "x", PackageSize.SMALL, 500, null,
                20_000, 20_000_001, 20_000_000, NOW)).hasMessageContaining("Cash on delivery");
        assertThatThrownBy(() -> DeliveryDetails.of(trip, "A", "0912345678", "x", PackageSize.SMALL, 500, null,
                20_000, -1, 20_000_000, NOW)).hasMessageContaining("Cash on delivery");
    }

    @Test
    void financeMarksTheCashRemittedOnce() {
        UUID staff = UUID.randomUUID();
        CodCollection collection = CodCollection.collected(UUID.randomUUID(), UUID.randomUUID(), 250_000, NOW);
        assertThat(collection.isRemitted()).isFalse();

        assertThat(collection.remit(staff, "  Nop tai van phong Q1 ", NOW.plusSeconds(3600))).isTrue();
        assertThat(collection.getRemittedBy()).isEqualTo(staff);
        assertThat(collection.getRemitNote()).isEqualTo("Nop tai van phong Q1");

        // Again: nothing changes.
        assertThat(collection.remit(UUID.randomUUID(), "other", NOW.plusSeconds(7200))).isFalse();
        assertThat(collection.getRemittedBy()).isEqualTo(staff);
        assertThat(collection.getRemittedAt()).isEqualTo(NOW.plusSeconds(3600));
    }

    @Test
    void refusesEmptyCollectionsAndLongNotes() {
        assertThatThrownBy(() -> CodCollection.collected(UUID.randomUUID(), UUID.randomUUID(), 0, NOW))
                .isInstanceOf(DomainException.class);
        CodCollection collection = CodCollection.collected(UUID.randomUUID(), UUID.randomUUID(), 1_000, NOW);
        assertThatThrownBy(() -> collection.remit(UUID.randomUUID(), "x".repeat(301), NOW))
                .hasMessageContaining("300");
    }
}
