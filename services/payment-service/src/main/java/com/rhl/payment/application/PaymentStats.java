package com.rhl.payment.application;

import com.rhl.common.web.DayRange;
import com.rhl.payment.infrastructure.persistence.PaymentStatsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Finance dashboard: money collected and refunded per local day (rhl.stats.zone). */
@Service
@RequiredArgsConstructor
public class PaymentStats {

    static final int MAX_DAYS = 90;

    private final PaymentStatsRepository stats;
    private final Clock clock;

    @Value("${rhl.stats.zone:Asia/Ho_Chi_Minh}")
    private ZoneId zone;

    /** @param net collected minus refunded that day */
    public record Day(LocalDate date, long collected, long rides, long deliveries, long fees, long refunded,
                      long net, long payments) {
    }

    public record Totals(long collected, long refunded, long net, long payments, long failed) {
    }

    public record Overview(LocalDate from, LocalDate to, String zone, String currency, Totals totals,
                           List<Day> daily) {
    }

    @Transactional(readOnly = true)
    public Overview overview(LocalDate from, LocalDate to, int days) {
        DayRange range = DayRange.of(from, to, days, MAX_DAYS, zone, clock.instant());
        Map<String, PaymentStatsRepository.DayCollected> collected =
                stats.collectedByDay(range.start(), range.end(), zone.getId()).stream()
                        .collect(Collectors.toMap(PaymentStatsRepository.DayCollected::getDay, Function.identity()));
        Map<String, Long> refunded = stats.refundedByDay(range.start(), range.end(), zone.getId()).stream()
                .collect(Collectors.toMap(PaymentStatsRepository.DayRefunded::getDay,
                        PaymentStatsRepository.DayRefunded::getRefunded));

        List<Day> daily = range.days().stream().map(date -> {
            PaymentStatsRepository.DayCollected c = collected.get(date.toString());
            long back = refunded.getOrDefault(date.toString(), 0L);
            return c == null ? new Day(date, 0, 0, 0, 0, back, -back, 0)
                    : new Day(date, c.getCollected(), c.getRides(), c.getDeliveries(), c.getFees(), back,
                    c.getCollected() - back, c.getPayments());
        }).toList();

        long in = daily.stream().mapToLong(Day::collected).sum();
        long out = daily.stream().mapToLong(Day::refunded).sum();
        Totals totals = new Totals(in, out, in - out, daily.stream().mapToLong(Day::payments).sum(),
                stats.failed(range.start(), range.end()));
        return new Overview(range.from(), range.to(), zone.getId(), "VND", totals, daily);
    }
}
