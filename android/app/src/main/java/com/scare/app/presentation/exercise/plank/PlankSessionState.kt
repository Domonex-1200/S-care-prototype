package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.session.WorkoutPreparationReason
import com.scare.app.session.WorkoutSessionProgress
import java.time.Instant

/** acceptedHoldDurationMs remains the total across completed sets and the current unfinished set. */
data class PlankSessionState(
    val sessionStatus: ExerciseSessionStatus = ExerciseSessionStatus.IDLE,
    val progress: WorkoutSessionProgress = WorkoutSessionProgress.READY,
    val preparationReason: WorkoutPreparationReason? = null,
    val acceptedHoldDurationMs: Long = 0,
    val startedAt: Instant? = null,
    val endedAt: Instant? = null,
    val durationMs: Long = 0,
    val measurementSegmentId: Long? = null,
    val config: PlankSessionConfig? = null,
    val currentSetNumber: Int = 1,
    val currentSetHoldDurationMs: Long = 0,
    val completedSetHoldDurations: List<Long> = emptyList(),
    val outcome: PlankSessionOutcome? = null,
    val readiness: com.scare.app.session.WorkoutReadiness? = null,
    val canSaveCompletedSetsOnExit: Boolean = false
)
