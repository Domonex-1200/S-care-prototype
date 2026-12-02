package com.scare.backend.domain.exerciserecord.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import java.time.Instant;
import java.util.List;

public record ExerciseRecordResponse(Long recordId, ExerciseType exerciseType, Instant startedAt,
        Instant endedAt, Long durationMs, Integer repetitionCount, Long holdDurationMs,
        Integer score, List<String> feedbackCodes, Instant createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) ExerciseSessionDetails sessionDetails,
        @JsonInclude(JsonInclude.Include.NON_NULL) tools.jackson.databind.JsonNode poseMeasurements,
        @JsonInclude(JsonInclude.Include.NON_NULL) com.scare.backend.domain.posefeedback.ReferencePoseAnalysis.Trend poseTrend) {}
