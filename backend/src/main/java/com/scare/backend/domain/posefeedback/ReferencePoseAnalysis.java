package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;

/** On-device measurements scored with the existing, explicitly unapproved pilot rubric. */
public final class ReferencePoseAnalysis {
    private ReferencePoseAnalysis() {}

    public record Trend(String rubricVersion, int score) {}

    public static PilotPoseScorer.Result evaluate(ExerciseRecordCreateRequest record) {
        if (!PoseEvaluationEntity.eligible(record)) return null;
        try {
            return new PilotPoseScorer().evaluate(measurements(record), record.sessionDetails());
        } catch (IllegalArgumentException invalidHistoricalMeasurement) {
            return null;
        }
    }

    static PoseMeasurements measurements(ExerciseRecordCreateRequest record) {
        return record.poseViewMeasurements() == null
                ? PoseMeasurements.parse(record.poseMeasurements().toString(), record.exerciseType())
                : PoseMeasurements.parseViews(record.poseViewMeasurements().toString(), record.exerciseType());
    }

    public static Trend trend(ExerciseRecordCreateRequest record) {
        var evaluated = evaluate(record);
        return evaluated == null || evaluated.score() == null ? null
                : new Trend(evaluated.rubricVersion(), evaluated.score());
    }
}
