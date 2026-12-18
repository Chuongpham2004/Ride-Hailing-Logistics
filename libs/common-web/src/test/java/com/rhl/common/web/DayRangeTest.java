package com.rhl.common.web;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DayRangeTest {

    private static final ZoneId HCM = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void endsTodayInTheZoneByDefault() {
        // 18:30 UTC on the 17th is already the 18th in Ho Chi Minh City (UTC+7).
        DayRange range = DayRange.of(null, null, 7, 90, HCM, Instant.parse("2026-12-17T18:30:00Z"));

        assertThat(range.from()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(range.to()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(range.days()).hasSize(7);
        assertThat(range.start()).isEqualTo(Instant.parse("2026-12-11T17:00:00Z"));
        assertThat(range.end()).isEqualTo(Instant.parse("2026-12-18T17:00:00Z"));
    }

    @Test
    void refusesReversedAndTooLongRanges() {
        Instant now = Instant.parse("2026-12-18T00:00:00Z");
        assertThatThrownBy(() -> DayRange.of(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1), 7, 90, HCM, now))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> DayRange.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 1), 7, 90, HCM, now))
                .hasMessageContaining("90");
        assertThat(DayRange.of(LocalDate.of(2026, 9, 3), LocalDate.of(2026, 12, 1), 7, 90, HCM, now).days())
                .hasSize(90);
    }
}
