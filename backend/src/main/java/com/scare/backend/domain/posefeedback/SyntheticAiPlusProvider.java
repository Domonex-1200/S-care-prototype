package com.scare.backend.domain.posefeedback;

import com.scare.backend.domain.exerciserecord.dto.ExerciseRecordCreateRequest;
import com.scare.backend.domain.user.*;
import java.util.List;
import java.util.function.LongPredicate;

/** Synthetic-only local authorization. Never a substitute for persistent user consent. */
final class SyntheticAiPlusProvider implements PoseAiFeedbackProvider {
    private final ExerciseRecordCreateRequest approved;
    private final LongPredicate accountAllowed;
    private final AiPlusFeedback adapter;
    SyntheticAiPlusProvider(ExerciseRecordCreateRequest approved, LongPredicate accountAllowed, AiPlusFeedback adapter) {
        this.approved = approved; this.accountAllowed = accountAllowed; this.adapter = adapter;
    }
    public AiPlusFeedback.Result generate(long owner, ExerciseRecordCreateRequest request, PilotPoseScorer.Result score) {
        if (!approved.equals(request) || !accountAllowed.test(owner)) return denied();
        // Derive score/evidence again from the approved fixture, so callers cannot substitute extra evidence.
        var expected = new PilotPoseScorer().evaluate(PoseMeasurements.parse(approved.poseMeasurements().toString(), approved.exerciseType()), approved.sessionDetails());
        if (!expected.equals(score)) return denied();
        return adapter.generate(request.exerciseType().name(), score, new AiPlusFeedback.PublicationGate() {
            public AiPlusFeedback.Consent current() { return new AiPlusFeedback.Consent(accountAllowed.test(owner), 1); }
            public boolean publishIfCurrent(long generation, AiPlusFeedback.Result result) { return accountAllowed.test(owner); }
        });
    }
    private static AiPlusFeedback.Result denied() {
        return new AiPlusFeedback.Result(AiPlusFeedback.State.SYNTHETIC_SCOPE_DENIED, "", List.of());
    }
}
