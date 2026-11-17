package com.scare.app.presentation.exercise.session

import com.scare.app.routine.*
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutSessionOutcome
import com.scare.app.presentation.exercise.plank.PlankSessionOutcome

/** Mapping only. No POST, session mutation or activation of Live SAVE_AND_EXIT. */
fun WorkoutSessionOutcome.toRoutineSessionReport(): RoutineSessionReport? {
    if (reason == WorkoutEndReason.RECORD_DISCARDED) return null
    val sets = completedSetRepetitions.mapIndexed { index, count ->
        RoutineSetResult(index + 1, RoutineSetStatus.COMPLETED, RoutinePerformance.Repetitions(count))
    } + if (reason != WorkoutEndReason.GOAL_COMPLETED && completedSetRepetitions.size < goal.setCount && currentSetRepetitions > 0)
        listOf(RoutineSetResult(completedSetRepetitions.size + 1, RoutineSetStatus.PARTIAL, RoutinePerformance.Repetitions(currentSetRepetitions))) else emptyList()
    return RoutineSessionReport.create(RoutineGoal.Repetition(goal), sets, startedAt, endedAt, durationMs,
        reason == WorkoutEndReason.GOAL_COMPLETED)
}
fun PlankSessionOutcome.toRoutineSessionReport(): RoutineSessionReport = RoutineSessionReport.create(
    RoutineGoal.Hold(config.goal), completedSetHoldDurations.mapIndexed { index, ms ->
        RoutineSetResult(index + 1, RoutineSetStatus.COMPLETED, RoutinePerformance.Hold(ms))
    }, startedAt, endedAt, durationMs, true)
