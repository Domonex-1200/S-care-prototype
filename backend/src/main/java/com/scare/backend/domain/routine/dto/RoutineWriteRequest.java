package com.scare.backend.domain.routine.dto;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import java.util.List;

/** Shared contract proposal. Array order is authoritative; IDs identify retained items. */
public record RoutineWriteRequest(String name, Long expectedRevision, List<Item> items) {
    public record Item(String routineItemId, ExerciseType exerciseType, Goal goal, Long restAfterMs) {}
    public record Goal(Integer setCount, Integer repetitionsPerSet, Long holdDurationMsPerSet) {}
}
