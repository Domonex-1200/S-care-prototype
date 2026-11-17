package com.scare.app.routine

import java.time.Instant

/** Accepted local exercise performance, NOT a server record/save receipt. */
@ConsistentCopyVisibility
data class RoutineSessionReport private constructor(val goal: RoutineGoal, val sets: List<RoutineSetResult>,
    val startedAt: Instant, val endedAt: Instant, val durationMs: Long, val goalCompleted: Boolean) {
    val totalPerformance get() = sets.fold(0L) { sum, set -> Math.addExact(sum, set.performance.amount) }
    init {
        require(durationMs >= 0 && !endedAt.isBefore(startedAt))
        require(sets.size <= goal.setCount && sets.map { it.setNumber } == (1..sets.size).toList())
        require(sets.dropLast(1).all { it.status == RoutineSetStatus.COMPLETED })
        sets.forEach { it.validate(goal, outgoing = true) }
        require(goalCompleted == (sets.size == goal.setCount && sets.all { it.status == RoutineSetStatus.COMPLETED }))
        require(if (goal is RoutineGoal.Hold) totalPerformance <= durationMs else totalPerformance <= Int.MAX_VALUE)
    }
    companion object {
        fun create(goal: RoutineGoal, sets: List<RoutineSetResult>, startedAt: Instant, endedAt: Instant,
            durationMs: Long, goalCompleted: Boolean) = RoutineSessionReport(goal, frozen(sets), startedAt, endedAt, durationMs, goalCompleted)
    }
}

/** Only available after the server has accepted START_ITEM; creates no Runtime or camera. */
data class RoutineSessionStart(val executionId: Long, val executionItemId: String, val attemptId: String, val goal: RoutineGoal) {
    init { require(executionId > 0); requireUuid(executionItemId); requireUuid(attemptId) }
}
