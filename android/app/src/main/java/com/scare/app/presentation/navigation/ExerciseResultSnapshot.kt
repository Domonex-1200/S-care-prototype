package com.scare.app.presentation.navigation

import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.RepetitionPoseMeasurement
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutSessionState
import com.scare.app.presentation.exercise.plank.PlankSessionState

/** Local, final display data only. No session owner, mutable collections, or camera references. */
@ConsistentCopyVisibility
data class ExerciseResultSnapshot internal constructor(
    val exerciseType: ExerciseType,
    val performance: ExerciseResultPerformance,
    val completedSets: Int,
    val durationMs: Long,
    val repetitionPoseMeasurements: List<RepetitionPoseMeasurement> = emptyList(),
    val holdPoseMeasurements: List<HoldSetPoseMeasurement> = emptyList(),
    val finalSetRepetitions: Int? = null
) {
    internal constructor(exerciseType: ExerciseType, totalRepetitions: Int, completedSets: Int, durationMs: Long) :
        this(exerciseType, ExerciseResultPerformance.Repetitions(totalRepetitions), completedSets, durationMs)
    val totalRepetitions: Int? get() = (performance as? ExerciseResultPerformance.Repetitions)?.count
    init { require((exerciseType == ExerciseType.PLANK) == (performance is ExerciseResultPerformance.Hold)) }
}

sealed interface ExerciseResultPerformance {
    data class Repetitions(val count: Int) : ExerciseResultPerformance
    data class Hold(val durationMs: Long) : ExerciseResultPerformance
}

internal fun canPresentExerciseResult(state: WorkoutSessionState): Boolean =
    state.progress == WorkoutSessionProgress.FINISHED &&
        state.saveConflict == null &&
        when (state.outcome?.reason) {
            WorkoutEndReason.GOAL_COMPLETED -> state.sessionStatus == ExerciseSessionStatus.COMPLETED
            WorkoutEndReason.REST_EXIT -> state.sessionStatus == ExerciseSessionStatus.CANCELLED
            else -> false
        }

internal fun exerciseResultSnapshot(state: WorkoutSessionState): ExerciseResultSnapshot? {
    if (!canPresentExerciseResult(state)) return null
    val outcome = state.outcome ?: return null
    return ExerciseResultSnapshot(outcome.goal.exerciseType, ExerciseResultPerformance.Repetitions(outcome.totalRepetitions),
        outcome.completedSetRepetitions.size, outcome.durationMs, repetitionPoseMeasurements = outcome.poseMeasurements,
        finalSetRepetitions = outcome.completedSetRepetitions.lastOrNull())
}
internal fun canPresentExerciseResult(state: PlankSessionState): Boolean =
    state.progress == WorkoutSessionProgress.FINISHED &&
        state.outcome?.let {
            state.config == it.config && state.sessionStatus ==
                if (it.goalCompleted) ExerciseSessionStatus.COMPLETED else ExerciseSessionStatus.CANCELLED
        } == true

internal fun exerciseResultSnapshot(state: PlankSessionState): ExerciseResultSnapshot? {
    if (!canPresentExerciseResult(state)) return null
    val outcome = state.outcome ?: return null
    return ExerciseResultSnapshot(ExerciseType.PLANK, ExerciseResultPerformance.Hold(outcome.acceptedHoldDurationMs),
        outcome.completedSetHoldDurations.size, outcome.durationMs, holdPoseMeasurements = outcome.poseMeasurements)
}
