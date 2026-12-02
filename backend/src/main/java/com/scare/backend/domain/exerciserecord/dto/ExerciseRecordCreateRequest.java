package com.scare.backend.domain.exerciserecord.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.scare.backend.domain.exerciserecord.ExerciseType;
import com.scare.backend.domain.exerciserecord.details.ExerciseSessionDetails;
import com.scare.backend.domain.exerciserecord.details.SessionDetailsValidator;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;
import java.util.List;

public record ExerciseRecordCreateRequest(
        @NotNull ExerciseType exerciseType,
        @NotNull Instant startedAt,
        @NotNull Instant endedAt,
        @NotNull @PositiveOrZero @Max(86_400_000L) Long durationMs,
        @PositiveOrZero Integer repetitionCount,
        @PositiveOrZero @Max(86_400_000L) Long holdDurationMs,
        Integer score,
        List<String> feedbackCodes,
        @JsonInclude(JsonInclude.Include.NON_NULL) ExerciseSessionDetails sessionDetails,
        @JsonInclude(JsonInclude.Include.NON_NULL) tools.jackson.databind.JsonNode poseMeasurements,
        @JsonInclude(JsonInclude.Include.NON_NULL) tools.jackson.databind.JsonNode poseViewMeasurements) {

    public ExerciseRecordCreateRequest(ExerciseType exerciseType, Instant startedAt, Instant endedAt,
            Long durationMs, Integer repetitionCount, Long holdDurationMs, Integer score, List<String> feedbackCodes,
            ExerciseSessionDetails sessionDetails, tools.jackson.databind.JsonNode poseMeasurements) {
        this(exerciseType, startedAt, endedAt, durationMs, repetitionCount, holdDurationMs, score, feedbackCodes,
                sessionDetails, poseMeasurements, null);
    }

    public ExerciseRecordCreateRequest(ExerciseType exerciseType, Instant startedAt, Instant endedAt,
            Long durationMs, Integer repetitionCount, Long holdDurationMs, Integer score, List<String> feedbackCodes) {
        this(exerciseType, startedAt, endedAt, durationMs, repetitionCount, holdDurationMs, score, feedbackCodes, null, null);
    }

    public ExerciseRecordCreateRequest(ExerciseType exerciseType, Instant startedAt, Instant endedAt,
            Long durationMs, Integer repetitionCount, Long holdDurationMs, Integer score, List<String> feedbackCodes,
            ExerciseSessionDetails sessionDetails) {
        this(exerciseType, startedAt, endedAt, durationMs, repetitionCount, holdDurationMs, score, feedbackCodes, sessionDetails, null);
    }
    public ExerciseRecordCreateRequest {
        if (poseMeasurements != null && poseMeasurements.isNull()) poseMeasurements = null;
        if (poseMeasurements != null) poseMeasurements = poseMeasurements.deepCopy();
        if (poseViewMeasurements != null) poseViewMeasurements = poseViewMeasurements.isNull() ? null : poseViewMeasurements.deepCopy();
    }
    @JsonIgnore
    @AssertTrue(message = "Pose measurements must match the exercise and collected session details.")
    public boolean isPoseMeasurementsValid() {
        return validMeasurements(poseMeasurements, false) && validMeasurements(poseViewMeasurements, true);
    }

    private boolean validMeasurements(tools.jackson.databind.JsonNode source, boolean viewAware) {
        if (source == null) return true;
        try {
            var parsed = viewAware
                    ? com.scare.backend.domain.posefeedback.PoseMeasurements.parseViews(source.toString(), exerciseType)
                    : com.scare.backend.domain.posefeedback.PoseMeasurements.parse(source.toString(), exerciseType);
            if (sessionDetails == null || !isSessionDetailsValid() || sessionDetails.sets() == null) return false;
            for (var set : parsed.sets()) {
                if (set.number() > sessionDetails.sets().size()) return false;
                var actual = sessionDetails.sets().get(set.number() - 1);
                if (exerciseType == ExerciseType.PLANK) {
                    if (!java.util.Objects.equals(set.acceptedHoldMs(), actual.holdDurationMs())) return false;
                } else if (set.repetitions().stream().anyMatch(r -> r.number() > actual.repetitionCount())) return false;
            }
            return true;
        } catch (IllegalArgumentException e) { return false; }
    }

    @JsonIgnore
    @AssertTrue(message = "Session details must have valid goals, ordered sets, matching totals and an allowed end reason.")
    public boolean isSessionDetailsValid() {
        return (sessionDetails == null || sessionDetails.timing() == null || sessionDetails.timing().matches(durationMs))
                && SessionDetailsValidator.isValid(sessionDetails, exerciseType, repetitionCount, holdDurationMs);
    }

    @JsonIgnore
    @AssertTrue(message = "Workout duration must be between zero and 24 hours.")
    public boolean isDurationValid() {
        return durationMs != null && durationMs >= 0 && durationMs <= 86_400_000L
                && (holdDurationMs == null || holdDurationMs >= 0 && holdDurationMs <= 86_400_000L);
    }

    @JsonIgnore
    @AssertTrue(message = "endedAt must not be before startedAt.")
    public boolean isTimeOrderValid() {
        return startedAt == null || endedAt == null || !endedAt.isBefore(startedAt);
    }

    @JsonIgnore
    @AssertTrue(message = "Repetition exercises require repetitionCount only; PLANK requires holdDurationMs only.")
    public boolean isPerformanceValid() {
        if (exerciseType == null) {
            return true; // @NotNull reports the missing type separately.
        }
        return switch (exerciseType) {
            case SQUAT, LUNGE, PUSH_UP -> repetitionCount != null && holdDurationMs == null;
            case PLANK -> repetitionCount == null && holdDurationMs != null;
        };
    }
}
