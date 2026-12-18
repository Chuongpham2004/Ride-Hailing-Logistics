package com.rhl.trip.api;

import com.rhl.common.security.CurrentUser;
import com.rhl.common.web.ApiResponse;
import com.rhl.trip.application.TripStatsService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Dashboard numbers; days are local calendar days (rhl.stats.zone), both ends included. */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class TripStatsController {

    private final TripStatsService stats;

    /** Defaults to the last {@code days} days up to today. */
    @GetMapping("/admin/trips/stats")
    @PreAuthorize("hasAnyRole('SUPPORT_STAFF', 'FINANCE_STAFF', 'ADMINISTRATOR')")
    public ApiResponse<TripStatsService.Overview> overview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "7") @Min(1) @Max(90) int days) {
        return ApiResponse.ok(stats.overview(from, to, days));
    }

    /** The signed-in driver's completed trips and fares per week, oldest first. */
    @GetMapping("/trips/stats/me")
    @PreAuthorize("hasRole('DRIVER')")
    public ApiResponse<List<TripStatsService.Week>> mine(@RequestParam(defaultValue = "8") @Min(1) @Max(26) int weeks) {
        return ApiResponse.ok(stats.driverWeeks(CurrentUser.get().id(), weeks));
    }
}
