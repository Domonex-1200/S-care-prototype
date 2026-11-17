package com.scare.app.routine

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.*
import java.time.Instant

internal fun uuid(n: Int) = "00000000-0000-0000-0000-${n.toString().padStart(12, '0')}"
internal val epoch: Instant = Instant.EPOCH
internal fun rep(type: ExerciseType = ExerciseType.SQUAT, sets: Int = 1) = RoutineGoal.Repetition(RepetitionWorkoutGoal(type, 3, sets))
internal fun hold() = RoutineGoal.Hold(PlankWorkoutGoal(1000, 1))
internal fun snapshot(goals: List<RoutineGoal> = listOf(rep(), rep()), sourceId: Long = 1) = RoutineExecutionSnapshot.create(
    sourceId, 2, RoutineExecutionScope.ROUTINE, "루틴", goals.mapIndexed { index, goal ->
        RoutineSnapshotItem(uuid(index + 1), uuid(index + 11), index + 1, index + 1, goal, 10000)
    })
internal fun full(goal: RoutineGoal) = (1..goal.setCount).map {
    RoutineSetResult(it, RoutineSetStatus.COMPLETED, if (goal is RoutineGoal.Hold) RoutinePerformance.Hold(goal.targetPerSet)
        else RoutinePerformance.Repetitions(goal.targetPerSet.toInt()))
}
internal fun partial(goal: RoutineGoal) = RoutineSetResult(1, RoutineSetStatus.PARTIAL,
    if (goal is RoutineGoal.Hold) RoutinePerformance.Hold(500) else RoutinePerformance.Repetitions(1))
internal fun row(s: RoutineExecutionSnapshot, index: Int, status: RoutineItemStatus, sets: List<RoutineSetResult>? = null,
    attemptNumber: Int = index + 101, sealed: Boolean = status in setOf(RoutineItemStatus.COMPLETED, RoutineItemStatus.PARTIAL)):
    RoutineItemProgress {
    val goal = s.items[index].goal
    val attempts = if (status == RoutineItemStatus.WAITING || status == RoutineItemStatus.SKIPPED) emptyList() else
        listOf(RoutineAttempt.create(uuid(attemptNumber), epoch, 0,
            sets ?: if (status == RoutineItemStatus.COMPLETED) full(goal) else emptyList(),
            if (sealed) index + 100L else null, if (sealed) epoch.plusMillis(10000) else null))
    return RoutineItemProgress.create(s.items[index].executionItemId, status, attempts)
}
internal fun execution(s: RoutineExecutionSnapshot = snapshot(), statuses: List<RoutineItemStatus> = s.items.map { RoutineItemStatus.WAITING },
    revision: Long = 0, status: RoutineExecutionStatus = RoutineExecutionStatus.RUNNING,
    rows: List<RoutineItemProgress> = statuses.mapIndexed { index, state -> row(s, index, state) },
    id: Long = 10, authority: Long = 1,
    segments: List<RoutineTimeSegment> = listOf(RoutineTimeSegment("initial", epoch, epoch.plusMillis(10000), 10000, status != RoutineExecutionStatus.RUNNING))
) = RoutineExecution.create(id, revision, authority, status, s, rows, segments,
    if (status in setOf(RoutineExecutionStatus.COMPLETED, RoutineExecutionStatus.PARTIALLY_COMPLETED, RoutineExecutionStatus.ABORTED)) segments.last().reportedAt else null)
internal fun tracker(e: RoutineExecution = execution()) = RoutineExecutionTracker().also {
    it.observe(e); check(it.confirmAuthority(it.beginAuthorityCheck(), e.executionId, e.revision, e.authorityVersion))
}
internal fun report(goal: RoutineGoal, complete: Boolean = true) = RoutineSessionReport.create(goal,
    if (complete) full(goal) else listOf(partial(goal)), epoch, epoch.plusMillis(10000), 10000, complete)
