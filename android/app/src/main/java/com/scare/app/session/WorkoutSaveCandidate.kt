package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionSummary
import java.time.Instant

/** Created by the controller with a defensively copied, unmodifiable set list. */
@ConsistentCopyVisibility
data class WorkoutSaveCandidate internal constructor(
    val candidateId: String,
    val goal: RepetitionWorkoutGoal,
    val currentSetNumber: Int,
    val completedSetRepetitions: List<Int>,
    val currentSetRepetitions: Int,
    val startedAt: Instant,
    val endedAt: Instant,
    val durationMs: Long,
    val poseMeasurements: List<RepetitionPoseMeasurement> = emptyList(),
    val timing: WorkoutPhaseTiming? = null
) {
    val totalRepetitions: Int
        get() = completedSetRepetitions.sum() + currentSetRepetitions

    fun toSummary(): ExerciseSessionSummary = ExerciseSessionSummary(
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

enum class WorkoutSaveStatus {
    IN_FLIGHT,
    SAVED,
    NOT_SAVED_CONFIRMED,
    OUTCOME_UNKNOWN
}

@ConsistentCopyVisibility
data class WorkoutSaveAttempt internal constructor(
    val candidateId: String,
    val requestId: String,
    val status: WorkoutSaveStatus
)

data class WorkoutSaveConflict(
    val candidateId: String,
    val requestId: String,
    val confirmedStatus: WorkoutSaveStatus,
    val conflictingStatus: WorkoutSaveStatus
)
