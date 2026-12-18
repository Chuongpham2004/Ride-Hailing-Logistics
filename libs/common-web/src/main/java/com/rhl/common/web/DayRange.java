package com.rhl.common.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Calendar days {@code from} to {@code to} (both included) in one time zone, for statistics that
 * group by local day. {@link #start()} and {@link #end()} are the instants to query with,
 * {@code end} exclusive.
 */
public record DayRange(LocalDate from, LocalDate to, ZoneId zone) {

    public DayRange {
        Objects.requireNonNull(from);
        Objects.requireNonNull(to);
        Objects.requireNonNull(zone);
    }

    /**
     * @param from    first day, default {@code days - 1} days before {@code to}
     * @param to      last day, default today in {@code zone}
     * @param days    length used when {@code from} is missing
     * @param maxDays longest range accepted
     * @throws ApiException 422 when the range is reversed or too long
     */
    public static DayRange of(LocalDate from, LocalDate to, int days, int maxDays, ZoneId zone, Instant now) {
        LocalDate last = to != null ? to : LocalDate.ofInstant(now, zone);
        LocalDate first = from != null ? from : last.minusDays(days - 1L);
        if (first.isAfter(last)) {
            throw ApiException.rule("The range must start on or before its last day");
        }
        DayRange range = new DayRange(first, last, zone);
        if (range.days().size() > maxDays) {
            throw ApiException.rule("The range is at most " + maxDays + " days");
        }
        return range;
    }

    public Instant start() {
        return from.atStartOfDay(zone).toInstant();
    }

    public Instant end() {
        return to.plusDays(1).atStartOfDay(zone).toInstant();
    }

    /** Every day of the range, in order, so days without data still get a row. */
    public List<LocalDate> days() {
        return from.datesUntil(to.plusDays(1)).toList();
    }
}
