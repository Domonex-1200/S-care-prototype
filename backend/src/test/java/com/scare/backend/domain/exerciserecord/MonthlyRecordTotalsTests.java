package com.scare.backend.domain.exerciserecord;

import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.statistics.MonthlyRecordTotals;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MonthlyRecordTotalsTests {
    private static final Instant START = Instant.parse("2024-02-29T00:00:00Z");

    @Test void emptyAndCollectedEmptySetsAreKnownZeroWhileUnknownSetsAreNull() {
        var totals = new MonthlyRecordTotals(ZoneId.of("UTC"));
        assertEquals(0L, totals.result().completedSetCount());
        assertEquals(0, totals.result().workoutCount());
        var empty = new ExerciseSessionDetails(1, null, List.of(), null);
        totals.add(START, new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, 0L, 0, null, null, List.of(), empty));
        assertEquals(0L, totals.result().completedSetCount());
        assertEquals(1, totals.result().recordsWithSetDetails());
        totals.add(START, new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, 0L, 0, null, null, List.of()));
        assertNull(totals.result().completedSetCount());
        assertEquals(0, totals.result().knownCompletedSetCount());
        assertEquals(1, totals.result().recordsWithoutSetDetails());
        assertEquals(2, totals.result().workoutCount());
        assertEquals(1, totals.result().workoutDays());
    }

    @Test void durationOverflowCannotSilentlyWrapIntoNegativeStatistics() {
        var totals = new MonthlyRecordTotals(ZoneId.of("UTC"));
        totals.add(START, new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, Long.MAX_VALUE, 0, null, null, null));
        totals.add(START, new ExerciseRecordCreateRequest(ExerciseType.SQUAT, START, START, 1L, 0, null, null, null));
        assertEquals(Long.MAX_VALUE, totals.result().totalDurationMs());
    }
}
