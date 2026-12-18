package com.rhl.trip.application;

import com.rhl.common.web.ApiException;
import com.rhl.common.web.DayRange;
import com.rhl.trip.infrastructure.persistence.TripStatsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dashboard numbers: staff see trips by day and hour, the busiest drivers and the cash on delivery
 * still held; a driver sees their own weeks. Fares are the quoted fares of completed trips (what
 * the customer accepted, BR-007), not payments: those are payment-service's.
 */
@Service
@RequiredArgsConstructor
public class TripStatsService {

    static final int MAX_DAYS = 90;
    static final int MAX_WEEKS = 26;
    private static final int TOP_DRIVERS = 5;

    private final TripStatsRepository stats;
    private final Clock clock;

    @Value("${rhl.stats.zone:Asia/Ho_Chi_Minh}")
    private ZoneId zone;

    public record Day(LocalDate date, long created, long completed, long rides, long deliveries, long cancelled,
                      long noDriver, long fares) {
    }

    public record Totals(long created, long completed, long cancelled, long noDriver, long fares,
                         Double cancelRate) {
    }

    public record TopDriver(UUID driverId, long trips, long fares, Double average, long ratings) {
    }

    public record CodHeld(long amount, long drivers) {
    }

    /** @param hourly trips booked in each local hour, index 0 to 23 */
    public record Overview(LocalDate from, LocalDate to, String zone, Totals totals, List<Day> daily,
                           List<Long> hourly, List<TopDriver> topDrivers, CodHeld codHeld) {
    }

    public record Week(LocalDate weekStart, long trips, long fares) {
    }

    @Transactional(readOnly = true)
    public Overview overview(LocalDate from, LocalDate to, int days) {
        DayRange range = DayRange.of(from, to, days, MAX_DAYS, zone, clock.instant());
        Map<String, TripStatsRepository.DayCounts> found = stats.byDay(range.start(), range.end(), zone.getId())
                .stream().collect(Collectors.toMap(TripStatsRepository.DayCounts::getDay, Function.identity()));
        List<Day> daily = range.days().stream().map(date -> {
            TripStatsRepository.DayCounts c = found.get(date.toString());
            return c == null ? new Day(date, 0, 0, 0, 0, 0, 0, 0)
                    : new Day(date, c.getCreated(), c.getCompleted(), c.getRides(), c.getDeliveries(),
                    c.getCancelled(), c.getNoDriver(), c.getFares());
        }).toList();

        long created = daily.stream().mapToLong(Day::created).sum();
        long cancelled = daily.stream().mapToLong(Day::cancelled).sum();
        Totals totals = new Totals(created, daily.stream().mapToLong(Day::completed).sum(), cancelled,
                daily.stream().mapToLong(Day::noDriver).sum(), daily.stream().mapToLong(Day::fares).sum(),
                created == 0 ? null : (double) cancelled / created);

        Long[] hourly = new Long[24];
        Arrays.fill(hourly, 0L);
        stats.byHour(range.start(), range.end(), zone.getId()).forEach(h -> hourly[h.getHour()] = h.getCount());

        List<TopDriver> top = stats.topDrivers(range.start(), range.end(), TOP_DRIVERS).stream()
                .map(d -> new TopDriver(d.getDriverId(), d.getTrips(), d.getFares(), d.getAverage(), d.getRatings()))
                .toList();
        TripStatsRepository.CodHeld held = stats.codHeld();

        return new Overview(range.from(), range.to(), zone.getId(), totals, daily, List.of(hourly), top,
                new CodHeld(held.getAmount(), held.getDrivers()));
    }

    /** The driver's last {@code weeks} weeks, this one included, oldest first. */
    @Transactional(readOnly = true)
    public List<Week> driverWeeks(UUID driverId, int weeks) {
        if (weeks < 1 || weeks > MAX_WEEKS) {
            throw ApiException.rule("Weeks must be between 1 and " + MAX_WEEKS);
        }
        LocalDate thisWeek = LocalDate.ofInstant(clock.instant(), zone)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate first = thisWeek.minusWeeks(weeks - 1L);
        Map<String, TripStatsRepository.WeekTotal> found = stats.driverWeeks(driverId,
                        first.atStartOfDay(zone).toInstant(), thisWeek.plusWeeks(1).atStartOfDay(zone).toInstant(),
                        zone.getId())
                .stream().collect(Collectors.toMap(TripStatsRepository.WeekTotal::getWeek, Function.identity()));
        List<Week> result = new ArrayList<>(weeks);
        for (LocalDate week = first; !week.isAfter(thisWeek); week = week.plusWeeks(1)) {
            TripStatsRepository.WeekTotal w = found.get(week.toString());
            result.add(new Week(week, w == null ? 0 : w.getTrips(), w == null ? 0 : w.getFares()));
        }
        return result;
    }
}
