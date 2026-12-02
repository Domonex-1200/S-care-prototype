package com.scare.app.session

import com.scare.app.analysis.common.ExerciseSessionStatus
import java.time.Instant

@ConsistentCopyVisibility
data class WorkoutSessionState internal constructor(
    val goal: RepetitionWorkoutGoal,
    val sessionStatus: ExerciseSessionStatus,
    val progress: WorkoutSessionProgress,
    val preparationReason: WorkoutPreparationReason?,
    val currentSetNumber: Int,
    val currentSetRepetitions: Int,
    val completedSetRepetitions: List<Int>,
    val startedAt: Instant?,
    val endedAt: Instant?,
    val durationMs: Long,
    val measurementSegmentId: Long?,
    val saveCandidate: WorkoutSaveCandidate?,
    val saveAttempt: WorkoutSaveAttempt?,
    val outcome: WorkoutSessionOutcome?,
    val saveConflict: WorkoutSaveConflict?,
    val readiness: WorkoutReadiness? = null,
    val canSaveCompletedSetsOnExit: Boolean = false,
    val activeExerciseMs: Long? = null
) {
    val totalRepetitions: Int
        get() = completedSetRepetitions.sum() + currentSetRepetitions
}
