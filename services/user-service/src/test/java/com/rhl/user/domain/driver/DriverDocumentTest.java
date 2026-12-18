package com.rhl.user.domain.driver;

import com.rhl.user.domain.DomainException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static com.rhl.user.domain.driver.DriverFixtures.NOW;
import static com.rhl.user.domain.driver.DriverFixtures.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DriverDocumentTest {

    private final UUID driverId = UUID.randomUUID();

    @Test
    void acceptsAPaperIssuedTodayOrEarlier() {
        assertThat(submit(TODAY).getIssuedOn()).isEqualTo(TODAY);
        assertThat(submit(TODAY.minusYears(3)).getIssuedOn()).isEqualTo(TODAY.minusYears(3));
    }

    @Test
    void allowsTheDriversOwnDateAheadOfUtc() {
        // Early morning in Vietnam (UTC+7) is still yesterday in UTC.
        assertThat(submit(TODAY.plusDays(1)).getIssuedOn()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void refusesAnIssueDateInTheFuture() {
        assertThatThrownBy(() -> submit(TODAY.plusDays(2)))
                .isInstanceOf(DomainException.class)
                .hasMessage("Issue date cannot be in the future");
    }

    @Test
    void refusesAnExpiryNotAfterTheIssueDate() {
        assertThatThrownBy(() -> DriverDocument.submit(driverId, null, DocumentType.DRIVER_LICENSE, "B2-1234",
                TODAY.minusDays(1), TODAY.minusDays(1), null, NOW))
                .isInstanceOf(DomainException.class)
                .hasMessage("Expiry date must be after issue date");
    }

    private DriverDocument submit(LocalDate issuedOn) {
        return DriverDocument.submit(driverId, null, DocumentType.DRIVER_LICENSE, "B2-1234", issuedOn,
                TODAY.plusYears(10), null, NOW);
    }
}
