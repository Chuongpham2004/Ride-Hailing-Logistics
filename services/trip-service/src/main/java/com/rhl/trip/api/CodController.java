package com.rhl.trip.api;

import com.rhl.common.security.CurrentUser;
import com.rhl.common.web.ApiResponse;
import com.rhl.trip.application.CodService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Finance reconciles cash on delivery: collections, cash each driver holds, marking it remitted. */
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/trips/cod")
@PreAuthorize("hasAnyRole('FINANCE_STAFF', 'ADMINISTRATOR')")
public class CodController {

    private final CodService cod;

    public record RemitRequest(@Size(max = 300) String note) {
    }

    @GetMapping
    public ApiResponse<List<CodService.CollectionView>> search(
            @RequestParam(required = false) UUID driverId,
            @RequestParam(required = false) CodService.Status status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit) {
        return ApiResponse.ok(cod.search(driverId, status, from, to, limit));
    }

    /** Cash each driver still holds, largest first. */
    @GetMapping("/outstanding")
    public ApiResponse<List<CodService.OutstandingView>> outstanding() {
        return ApiResponse.ok(cod.outstanding());
    }

    @PostMapping("/{tripId}/remit")
    public ApiResponse<CodService.CollectionView> remit(@PathVariable UUID tripId,
                                                        @Valid @RequestBody(required = false) RemitRequest request) {
        return ApiResponse.ok(cod.remit(CurrentUser.get().id(), tripId, request == null ? null : request.note()));
    }
}
