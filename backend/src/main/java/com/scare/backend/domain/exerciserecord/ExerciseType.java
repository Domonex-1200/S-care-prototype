package com.scare.backend.domain.exerciserecord;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum ExerciseType {
    SQUAT,
    LUNGE,
    PUSH_UP,
    PLANK;

    // The wire contract uses names; Jackson's default ordinal binding would accept 0 as SQUAT.
    @JsonCreator
    public static ExerciseType fromWire(String value) {
        return value == null ? null : ExerciseType.valueOf(value);
    }
}
