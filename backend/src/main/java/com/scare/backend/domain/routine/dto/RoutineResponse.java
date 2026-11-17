package com.scare.backend.domain.routine.dto;

import com.scare.backend.domain.exerciserecord.ExerciseType;
import java.time.Instant;
import java.util.List;

public record RoutineResponse(Long routineId, long revision, String name, Long sourceTemplateId,
                              Long sourceTemplateRevision, List<Item> items, Instant createdAt, Instant updatedAt) {
    public record Item(String routineItemId, int position, ExerciseType exerciseType,
                       RoutineWriteRequest.Goal goal, long restAfterMs) {}
}
