package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import java.util.List;

/** General member path: explicit consent and measured facts, independent of pilot scoring. */
public final class MemberFeedbackProvider implements PoseAiFeedbackProvider {
    private final AiConsentService consents;
    private final MemberGptFeedback adapter;
    public MemberFeedbackProvider(AiConsentService consents, MemberGptFeedback adapter) { this.consents = consents; this.adapter = adapter; }
    public boolean requiresConsent() { return true; }
    public AiPlusFeedback.Result generate(long owner, ExerciseRecordCreateRequest request, PilotPoseScorer.Result score) {
        return generate(owner, request, score, consents.snapshot(owner).generation());
    }
    public AiPlusFeedback.Result generate(long owner, ExerciseRecordCreateRequest request, PilotPoseScorer.Result score, long generation) {
        var consent = consents.snapshot(owner);
        if (!consent.enabled()) return new AiPlusFeedback.Result(AiPlusFeedback.State.NO_CONSENT, "", List.of());
        if (consent.generation() != generation) return new AiPlusFeedback.Result(AiPlusFeedback.State.STALE_CONSENT, "", List.of());
        if (adapter == null) return new AiPlusFeedback.Result(AiPlusFeedback.State.CONFIGURATION_ERROR, "", List.of());
        return adapter.generate(request);
    }
}
