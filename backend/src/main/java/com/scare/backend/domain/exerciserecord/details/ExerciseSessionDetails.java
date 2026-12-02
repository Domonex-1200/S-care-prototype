package com.scare.backend.domain.exerciserecord.details;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Review draft: collected session summaries only; never pose/frame data. */
public record ExerciseSessionDetails(Integer schemaVersion, Goal goal, List<SetResult> sets, EndReason endReason,
                                     @JsonInclude(JsonInclude.Include.NON_NULL) Timing timing) {
    public ExerciseSessionDetails {
        if (sets != null) sets = Collections.unmodifiableList(new ArrayList<>(sets));
    }
    public ExerciseSessionDetails(Integer schemaVersion, Goal goal, List<SetResult> sets, EndReason endReason) {
        this(schemaVersion, goal, sets, endReason, null);
    }

    public record Timing(Long elapsedMs, Long activeMs, Long activeWithRestMs) {
        public boolean matches(Long durationMs) {
            return elapsedMs != null && elapsedMs.equals(durationMs) && activeMs != null && activeWithRestMs != null
                    && activeMs >= 0 && activeMs <= activeWithRestMs && activeWithRestMs <= elapsedMs;
        }
    }

    public record Goal(Integer setCount, Integer repetitionsPerSet, Long holdDurationMsPerSet) {}

    public record SetResult(Integer setNumber, SetStatus status, Integer repetitionCount, Long holdDurationMs) {}

    public enum SetStatus {
        COMPLETED, PARTIAL;

        @JsonCreator
        public static SetStatus fromWire(String value) {
            return value == null ? null : valueOf(value);
        }
    }

    public enum EndReason {
        GOAL_COMPLETED, PARTIAL_RECORD_SAVED, RECORD_DISCARDED;

        @JsonCreator
        public static EndReason fromWire(String value) {
            return value == null ? null : valueOf(value);
        }
    }
}
