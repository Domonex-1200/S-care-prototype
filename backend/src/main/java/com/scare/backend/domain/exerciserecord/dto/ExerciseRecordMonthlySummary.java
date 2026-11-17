package com.scare.backend.domain.exerciserecord.dto;

public record ExerciseRecordMonthlySummary(String month, String timezone, Totals totals) {
    public record Totals(long workoutCount, int workoutDays, int exerciseKinds,
                         long totalDurationMs, long totalRepetitions, long totalHoldDurationMs,
                         Long completedSetCount, long knownCompletedSetCount,
                         long recordsWithSetDetails, long recordsWithoutSetDetails) {}
}
