package com.rhl.trip.api;

import com.rhl.common.security.CurrentUser;
import com.rhl.common.web.ApiResponse;
import com.rhl.trip.application.RatingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Two-way ratings after a completed trip (customer ↔ driver) and the staff view of low-rated drivers. */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class RatingController {

    private final RatingService ratings;

    public record RateRequest(@Min(1) @Max(5) int stars, @Size(max = 300) String comment) {
    }

    /** The customer rates the driver, or the driver the customer; once, after completion. */
    @PostMapping("/trips/{tripId}/rating")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    public ApiResponse<RatingService.RatingView> rate(@PathVariable UUID tripId,
                                                      @Valid @RequestBody RateRequest request) {
        return ApiResponse.ok(ratings.rate(CurrentUser.get(), tripId, request.stars(), request.comment()));
    }

    @GetMapping("/trips/{tripId}/rating")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    public ApiResponse<RatingService.MyRating> mine(@PathVariable UUID tripId) {
        return ApiResponse.ok(ratings.mine(CurrentUser.get(), tripId));
    }

    /** The caller's own score: what the other side gave them. */
    @GetMapping("/trips/ratings/me")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'DRIVER')")
    public ApiResponse<RatingService.Summary> received() {
        return ApiResponse.ok(ratings.received(CurrentUser.get()));
    }

    /** Drivers customers rate lowest, to look into or suspend (user-service). */
    @GetMapping("/admin/trips/ratings/drivers")
    @PreAuthorize("hasAnyRole('SUPPORT_STAFF', 'ADMINISTRATOR')")
    public ApiResponse<List<RatingService.DriverScoreView>> lowRatedDrivers(
            @RequestParam(defaultValue = "3.5") @DecimalMin("1.0") @DecimalMax("5.0") double maxAverage,
            @RequestParam(defaultValue = "3") @Min(1) @Max(1000) int minCount,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return ApiResponse.ok(ratings.lowRatedDrivers(maxAverage, minCount, limit));
    }
}
