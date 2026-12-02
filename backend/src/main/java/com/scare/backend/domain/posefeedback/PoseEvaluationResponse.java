package com.scare.backend.domain.posefeedback;

import java.util.List;

public record PoseEvaluationResponse(long recordId, String evaluationStatus, String rubricVersion,
        String approval, Integer score, List<PilotPoseScorer.SetScore> sets, String aiStatus,
        String promptVersion, String summary, List<AiPlusFeedback.Feedback> feedback, String model,
        List<PilotPoseScorer.ViewScore> viewScores) {}
