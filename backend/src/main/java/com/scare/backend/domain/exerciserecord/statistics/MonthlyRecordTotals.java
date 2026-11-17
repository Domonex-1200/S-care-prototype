package com.scare.backend.domain.exerciserecord.statistics;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordMonthlySummary.Totals;
import java.time.*;
import java.util.*;
import static com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails.SetStatus.COMPLETED;

/** Aggregates exercise records only; routine execution headers must never enter this input. */
public final class MonthlyRecordTotals {
    private final ZoneId timezone;
    private final Set<LocalDate> days = new HashSet<>();
    private final Set<ExerciseType> kinds = EnumSet.noneOf(ExerciseType.class);
    private long workouts, durationMs, repetitions, holdMs, knownSets, withSets, withoutSets;

    public MonthlyRecordTotals(ZoneId timezone) { this.timezone = timezone; }

    public void add(Instant startedAt, ExerciseRecordCreateRequest record) {
        workouts = boundedAdd(workouts, 1);
        days.add(startedAt.atZone(timezone).toLocalDate());
        kinds.add(record.exerciseType());
        durationMs = boundedAdd(durationMs, record.durationMs());
        if (record.exerciseType() == ExerciseType.PLANK) holdMs = boundedAdd(holdMs, record.holdDurationMs());
        else repetitions = boundedAdd(repetitions, record.repetitionCount());
        var details = record.sessionDetails();
        if (details == null || details.sets() == null) {
            withoutSets = boundedAdd(withoutSets, 1);
        } else {
            withSets = boundedAdd(withSets, 1);
            knownSets = boundedAdd(knownSets, details.sets().stream().filter(set -> set.status() == COMPLETED).count());
        }
    }

    // Legacy records may predate request bounds. Saturate rather than fail the entire month.
    private static long boundedAdd(long total, long value) {
        long nonnegative = Math.max(0, value);
        return total > Long.MAX_VALUE - nonnegative ? Long.MAX_VALUE : total + nonnegative;
    }

    public Totals result() {
        return new Totals(workouts, days.size(), kinds.size(), durationMs, repetitions, holdMs,
                withoutSets == 0 ? Long.valueOf(knownSets) : null, knownSets, withSets, withoutSets);
    }
}
