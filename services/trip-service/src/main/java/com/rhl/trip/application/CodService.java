package com.rhl.trip.application;

import com.rhl.common.web.ApiException;
import com.rhl.trip.domain.CodCollection;
import com.rhl.trip.infrastructure.persistence.CodCollectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Finance's reconciliation of cash on delivery: what each driver collected and still holds, and
 * marking a collection remitted once the driver handed the cash over (audited).
 */
@Service
@RequiredArgsConstructor
public class CodService {

    private final CodCollectionRepository collections;
    private final AuditLog audit;
    private final Clock clock;

    public enum Status { OUTSTANDING, REMITTED }

    public record CollectionView(UUID tripId, UUID driverId, long amount, Instant collectedAt, Instant remittedAt,
                                 UUID remittedBy, String remitNote) {

        static CollectionView of(CodCollection c) {
            return new CollectionView(c.getTripId(), c.getDriverId(), c.getAmount(), c.getCollectedAt(),
                    c.getRemittedAt(), c.getRemittedBy(), c.getRemitNote());
        }
    }

    public record OutstandingView(UUID driverId, long amount, long count) {
    }

    /** All filters optional; {@code to} is exclusive. */
    @Transactional(readOnly = true)
    public List<CollectionView> search(UUID driverId, Status status, Instant from, Instant to, int limit) {
        Boolean remitted = status == null ? null : status == Status.REMITTED;
        return collections.search(driverId, remitted, from, to, limit).stream().map(CollectionView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<OutstandingView> outstanding() {
        return collections.outstandingByDriver().stream()
                .map(o -> new OutstandingView(o.getDriverId(), o.getAmount(), o.getCount()))
                .toList();
    }

    /** Idempotent: a collection already remitted is returned unchanged and not audited again. */
    @Transactional
    public CollectionView remit(UUID staffId, UUID tripId, String note) {
        CodCollection collection = collections.findByIdForUpdate(tripId)
                .orElseThrow(() -> ApiException.notFound("COD collection"));
        if (collection.remit(staffId, note, clock.instant())) {
            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("driverId", collection.getDriverId().toString());
            delta.put("amount", collection.getAmount());
            audit.record(staffId, "COD_REMITTED", "TRIP", tripId, "SUCCESS", delta);
            collections.saveAndFlush(collection);
        }
        return CollectionView.of(collection);
    }
}
