package com.scare.backend.domain.exerciserecord.dto;

import java.time.LocalDate;
import java.util.List;

public record ExerciseRecordCalendar(String month, String timezone, List<Day> days) {
    public record Day(LocalDate date, long workoutCount) {}
}
