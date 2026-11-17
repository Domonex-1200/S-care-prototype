package com.scare.app.session

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FrameAnalysisResult

/**
 * PR 2 must attach segment/sequence at analysis input, not at callback delivery.
 * Sequence is assigned when a workout analysis input is accepted, before asynchronous processing.
 * Gaps may include inputs dropped before analyzer invocation or results not delivered.
 * The sequence difference is an upper bound on intervening analyzer calls.
 */
data class WorkoutAnalysisResult(
    val measurementSegmentId: Long,
    val sequenceNumber: Long,
    val result: FrameAnalysisResult,
    val topEvidence: WorkoutTopEvidence? = null
)

/**
 * The producer certifies actual TOP geometry using the analyzer's configured thresholds
 * on this very frame. TRACKING or a TOP phase alone is not sufficient, notably for lunge.
 * This is a boundary contract, not a PoseFrame evaluator.
 */
data class WorkoutTopEvidence(
    val measurementSegmentId: Long,
    val sequenceNumber: Long,
    val timestampMs: Long,
    val exerciseType: ExerciseType
)

enum class WorkoutEventDisposition {
    APPLIED,
    IGNORED,
    REJECTED
}

enum class WorkoutRejection {
    INVALID_STATE,
    STALE_SEGMENT,
    INVALID_ANALYSIS,
    INVALID_ORDER,
    COUNTER_DISCONTINUITY,
    SAVE_RESULT_CONFLICT
}

/** Events belong only to this call; reading state never re-emits completion events. */
data class WorkoutTransition(
    val disposition: WorkoutEventDisposition,
    val rejection: WorkoutRejection? = null,
    val completedSetNumber: Int? = null,
    val outcome: WorkoutSessionOutcome? = null
)
