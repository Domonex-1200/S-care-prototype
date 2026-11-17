package com.scare.backend.domain.posefeedback;

/** User-data providers remain disabled until persistent external-AI consent is implemented; local synthetic mode is separately scoped.
 * Integration tests install a mock provider using the real response validator. */
@FunctionalInterface
public interface PoseAiFeedbackProvider {
    AiPlusFeedback.Result generate(long ownerId, com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest request, PilotPoseScorer.Result score);
    default boolean requiresConsent() { return false; }
    default AiPlusFeedback.Result generate(long ownerId, com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest request,
            PilotPoseScorer.Result score, long consentGeneration) { return generate(ownerId, request, score); }
}
