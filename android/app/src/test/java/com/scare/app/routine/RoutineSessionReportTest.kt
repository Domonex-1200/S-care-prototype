package com.scare.app.routine

import com.scare.app.presentation.exercise.session.toRoutineSessionReport
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.session.*
import org.junit.Assert.*
import org.junit.Test

class RoutineSessionReportTest {
    private fun outcome(reason: WorkoutEndReason = WorkoutEndReason.GOAL_COMPLETED, completed: List<Int> = listOf(3),
        current: Int = 0, sets: Int = 1) = WorkoutSessionOutcome(reason, RepetitionWorkoutGoal(com.scare.app.analysis.common.ExerciseType.SQUAT, 3, sets),
        1, completed, current, epoch, epoch.plusMillis(10000), 10000)
    @Test fun completedRepetitionUsesControllerAcceptedSetsWithoutASaveClaim() {
        val report = outcome().toRoutineSessionReport()!!
        assertTrue(report.goalCompleted); assertEquals(3L, report.totalPerformance); assertEquals(rep(), report.goal)
    }
    @Test fun partialRepetitionKeepsCompletedAndCurrentSetsSeparate() {
        val report = outcome(WorkoutEndReason.PARTIAL_RECORD_SAVED, listOf(3), 1, 2).toRoutineSessionReport()!!
        assertFalse(report.goalCompleted); assertEquals(4L, report.totalPerformance)
        assertEquals(listOf(RoutineSetStatus.COMPLETED, RoutineSetStatus.PARTIAL), report.sets.map { it.status })
    }
    @Test fun discardedRepetitionDoesNotBecomeARoutineRecord() { assertNull(outcome(WorkoutEndReason.RECORD_DISCARDED).toRoutineSessionReport()) }
    @Test fun plankMapsAcceptedHoldWithoutARepetitionGoal() {
        val value = PlankSessionOutcome(PlankSessionConfig(PlankWorkoutGoal(1000, 1)), listOf(1000), epoch, epoch.plusMillis(10000), 10000)
        val report = value.toRoutineSessionReport()
        assertTrue(report.goal is RoutineGoal.Hold); assertEquals(RoutinePerformance.Hold(1000), report.sets.single().performance)
    }
    @Test fun partialPlankIsRepresentableWithoutInventingAFinalPlankOutcome() {
        val report = RoutineSessionReport.create(hold(), listOf(partial(hold())), epoch, epoch.plusMillis(1000), 1000, false)
        assertFalse(report.goalCompleted); assertEquals(500L, report.totalPerformance)
    }
    @Test fun zeroPerformancePartialReportAndEmptyBaselineDoNotClaimCompletion() {
        val report = outcome(WorkoutEndReason.PARTIAL_RECORD_SAVED, emptyList(), 0).toRoutineSessionReport()!!
        assertEquals(0L, report.totalPerformance); assertFalse(report.goalCompleted)
        assertThrows(IllegalArgumentException::class.java) { RoutineSessionReport.create(rep(), emptyList(), epoch, epoch, 0, true) }
    }
    @Test fun sessionReportsOwnImmutableListsAndValidateUnitsAndHoldDuration() {
        val source = full(rep()).toMutableList()
        val report = RoutineSessionReport.create(rep(), source, epoch, epoch.plusMillis(1000), 1000, true)
        source.clear(); assertEquals(1, report.sets.size)
        assertThrows(UnsupportedOperationException::class.java) { (report.sets as MutableList).clear() }
        assertThrows(IllegalArgumentException::class.java) { RoutineSessionReport.create(hold(), full(rep()), epoch, epoch.plusMillis(1000), 1000, true) }
        assertThrows(IllegalArgumentException::class.java) { RoutineSessionReport.create(hold(), full(hold()), epoch, epoch.plusMillis(500), 500, true) }
    }
}
