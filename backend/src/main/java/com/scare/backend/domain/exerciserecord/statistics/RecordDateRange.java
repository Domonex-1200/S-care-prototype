package com.scare.backend.domain.exerciserecord.statistics;

import java.time.*;

/** Inclusive local dates expressed as a half-open UTC interval, including DST transitions. */
public record RecordDateRange(LocalDate startDate, LocalDate endDate, ZoneId timezone,
                              Instant startInclusive, Instant endExclusive) {
    public static RecordDateRange dates(String start, String end, String timezone) {
        LocalDate first = date(start);
        LocalDate last = date(end);
        if (last.isBefore(first)) throw new IllegalArgumentException("endDate precedes startDate");
        return range(first, last, zone(timezone));
    }

    public static RecordDateRange month(String month, String timezone) {
        if (month == null || !month.matches("[0-9]{4}-[0-9]{2}") || month.startsWith("0000-"))
            throw new IllegalArgumentException("month must be yyyy-MM");
        YearMonth value = YearMonth.parse(month);
        return range(value.atDay(1), value.atEndOfMonth(), zone(timezone));
    }

    private static RecordDateRange range(LocalDate start, LocalDate end, ZoneId zone) {
        return new RecordDateRange(start, end, zone, start.atStartOfDay(zone).toInstant(),
                end.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private static LocalDate date(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || value.startsWith("0000-"))
            throw new IllegalArgumentException("date must be yyyy-MM-dd");
        return LocalDate.parse(value);
    }

    private static ZoneId zone(String value) {
        if (value == null || !ZoneId.getAvailableZoneIds().contains(value))
            throw new IllegalArgumentException("An explicit IANA timezone is required");
        return ZoneId.of(value);
    }
}
