package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionSummary
import java.time.Instant

enum class WorkoutEndReason {
    GOAL_COMPLETED,
    PARTIAL_RECORD_SAVED,
    REST_EXIT,
    RECORD_DISCARDED
}

/** A final local result. GOAL_COMPLETED does not imply a server save. */
@ConsistentCopyVisibility
data class WorkoutSessionOutcome internal constructor(
    val reason: WorkoutEndReason,
    val goal: RepetitionWorkoutGoal,
    val currentSetNumber: Int,
    val completedSetRepetitions: List<Int>,
    val currentSetRepetitions: Int,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationMs: Long,
    val candidateId: String? = null,
    val savedRequestId: String? = null,
    val poseMeasurements: List<RepetitionPoseMeasurement> = emptyList(),
    val timing: WorkoutPhaseTiming? = null
) {
    val totalRepetitions: Int
        get() = completedSetRepetitions.sum() + currentSetRepetitions

    /** Discarded progress is inspectable locally but is not a record to send. */
    fun toSummary(): ExerciseSessionSummary? =
        if (reason == WorkoutEndReason.RECORD_DISCARDED) {
            null
        } else {
            ExerciseSessionSummary(
                exerciseType = goal.exerciseType,
                startedAt = startedAt,
                endedAt = endedAt,
                durationMs = durationMs,
                repetitionCount = totalRepetitions,
                holdDurationMs = null,
                score = null,
                feedbackCodes = emptyList()
            )
        }
}
