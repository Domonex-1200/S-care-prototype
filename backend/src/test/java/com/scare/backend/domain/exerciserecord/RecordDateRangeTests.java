package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.statistics.RecordDateRange;
import java.time.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class RecordDateRangeTests {
    @Test void inclusiveKoreanDatesBecomeHalfOpenUtcBounds() {
        var range = RecordDateRange.dates("2024-02-29", "2024-02-29", "Asia/Seoul");
        assertEquals(Instant.parse("2024-02-28T15:00:00Z"), range.startInclusive());
        assertEquals(Instant.parse("2024-02-29T15:00:00Z"), range.endExclusive());
        var month = RecordDateRange.month("2024-02", "UTC");
        assertEquals(LocalDate.of(2024, 2, 29), month.endDate());
        assertEquals(Instant.parse("2024-03-01T00:00:00Z"), month.endExclusive());
    }

    @Test void dstAndSkippedLocalDateAreNotAssumedToBeTwentyFourHours() {
        var spring = RecordDateRange.dates("2024-03-10", "2024-03-10", "America/New_York");
        var fall = RecordDateRange.dates("2024-11-03", "2024-11-03", "America/New_York");
        assertEquals(23, Duration.between(spring.startInclusive(), spring.endExclusive()).toHours());
        assertEquals(25, Duration.between(fall.startInclusive(), fall.endExclusive()).toHours());
        var skipped = RecordDateRange.dates("2011-12-30", "2011-12-30", "Pacific/Apia");
        assertEquals(skipped.startInclusive(), skipped.endExclusive());
    }

    @ParameterizedTest
    @MethodSource("invalidDates")
    void invalidDateQueriesAreRejected(String start, String end, String zone) {
        assertThrows(RuntimeException.class, () -> RecordDateRange.dates(start, end, zone));
    }
    static Stream<Arguments> invalidDates() {
        return Stream.of(Arguments.of(null,"2024-02-29","UTC"), Arguments.of("2024-02-29",null,"UTC"),
                Arguments.of("2024-02-29","2024-02-29",null), Arguments.of("2024-02-29","2024-02-29","+09:00"),
                Arguments.of("2024-02-29","2024-02-29","Mars/Olympus"),
                Arguments.of("2023-02-29","2023-03-01","UTC"), Arguments.of("2024-03-01","2024-02-29","UTC"),
                Arguments.of("2024-2-01","2024-02-29","UTC"), Arguments.of("0000-01-01","2024-02-29","UTC"));
    }
}
