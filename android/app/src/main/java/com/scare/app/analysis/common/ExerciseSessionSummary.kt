package com.scare.app.analysis.common

import java.time.Instant

data class ExerciseSessionSummary(
    val exerciseType: ExerciseType,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationMs: Long,
    val repetitionCount: Int?,
    val holdDurationMs: Long?,
    val score: Int?,
    val feedbackCodes: List<FeedbackCode>
)