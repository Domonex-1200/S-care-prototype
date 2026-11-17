package com.scare.app.presentation.navigation

import androidx.lifecycle.ViewModel
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.exercise.session.WorkoutRuntimeFixture
import com.scare.app.session.SessionTestFixture
import com.scare.app.session.WorkoutEndReason
import com.scare.app.session.WorkoutSaveConflict
import com.scare.app.session.WorkoutSaveStatus
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.*
import org.junit.Test

class ExerciseResultSnapshotTest {
    private fun finished(type: ExerciseType = ExerciseType.SQUAT): SessionTestFixture =
        SessionTestFixture(2, 1, type).also {
            it.start(); it.clock.advance(65000); it.emit(1); it.emit(2)
        }

    private fun navigation(type: ExerciseType): ExerciseNavigationViewModel =
        ExerciseNavigationViewModel().also {
            it.openExerciseSelection()
            it.selectExercise(type); it.continueFromDetail()
            if (type != ExerciseType.PLANK) {
                it.editRepetitions("2"); it.editSets("1"); it.startRepetitionSession()
            }
        }

    @Test fun normalOutcomesForAllRepetitionExercisesUseFinalAcceptedValues() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val f = finished(type)
            val outcome = checkNotNull(f.state.outcome)
            val result = checkNotNull(exerciseResultSnapshot(f.state.copy(durationMs = 999000,
                currentSetRepetitions = 99, completedSetRepetitions = listOf(99))))
            assertEquals(WorkoutEndReason.GOAL_COMPLETED, outcome.reason)
            assertEquals(type, result.exerciseType)
            assertEquals(outcome.totalRepetitions, result.totalRepetitions)
            assertEquals(2, result.totalRepetitions)
            assertEquals(1, result.completedSets)
            assertEquals(65000L, result.durationMs)
        }
    }

    @Test fun actualAnalyzersCanFinishAndProduceResultSnapshots() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val f = WorkoutRuntimeFixture(2, 1, type)
            f.start(); f.clock.advance(65000); f.repetition(); f.repetition()
            assertEquals(WorkoutSessionProgress.FINISHED, f.state.progress)
            assertEquals(2, exerciseResultSnapshot(f.state)?.totalRepetitions)
        }
    }

    @Test fun onlyConfirmedGoalCompletionCanProduceAResult() {
        val state = finished().state
        WorkoutSessionProgress.entries.filter { it != WorkoutSessionProgress.FINISHED }.forEach {
            assertNull(exerciseResultSnapshot(state.copy(progress = it)))
        }
        assertNull(exerciseResultSnapshot(state.copy(outcome = null)))
        assertNull(exerciseResultSnapshot(state.copy(sessionStatus = ExerciseSessionStatus.CANCELLED)))
        assertNull(exerciseResultSnapshot(state.copy(saveConflict =
            WorkoutSaveConflict("c", "r", WorkoutSaveStatus.SAVED, WorkoutSaveStatus.NOT_SAVED_CONFIRMED))))
    }

    @Test fun discardedAndPartialSavedOutcomesAreNotNormalGoalResults() {
        val f = SessionTestFixture()
        f.start(); f.emit(1); f.controller.requestExit()
        f.controller.requestDiscard(); f.controller.confirmDiscard()
        assertEquals(WorkoutEndReason.RECORD_DISCARDED, f.state.outcome?.reason)
        assertNull(exerciseResultSnapshot(f.state))
        val completed = finished().state
        assertNull(exerciseResultSnapshot(completed.copy(outcome =
            completed.outcome?.copy(reason = WorkoutEndReason.PARTIAL_RECORD_SAVED))))
    }

    @Test fun handoffCapturesBeforeCleanupAndIsIdempotent() {
        val navigation = navigation(ExerciseType.SQUAT)
        val entry = checkNotNull(navigation.sessionEntry)
        var clearCount = 0
        var capturedDuringClear: ExerciseResultSnapshot? = null
        entry.viewModelStore.put("resource", object : ViewModel() {
            override fun onCleared() { clearCount++; capturedDuringClear = navigation.result }
        })
        val state = finished().state
        assertTrue(navigation.showResult(entry, state))
        assertEquals(ExerciseDestination.RESULT, navigation.destination)
        assertNull(navigation.sessionEntry)
        assertSame(navigation.result, capturedDuringClear)
        assertEquals(1, clearCount)
        assertFalse(navigation.showResult(entry, state))
        assertEquals(1, clearCount)
    }

    @Test fun wrongOwnerOrGoalCannotReplaceCurrentNavigation() {
        val navigation = navigation(ExerciseType.SQUAT)
        val entry = checkNotNull(navigation.sessionEntry)
        assertFalse(navigation.showResult(ExerciseSessionEntry(ExerciseType.SQUAT, entry.goal), finished().state))
        assertFalse(navigation.showResult(entry, finished(ExerciseType.LUNGE).state))
        assertEquals(ExerciseDestination.SESSION, navigation.destination)
        assertSame(entry, navigation.sessionEntry)
    }

    @Test fun resultTimeIsFrozenAcrossClockAdvanceAndDoneClearsSnapshot() {
        val f = finished()
        val navigation = navigation(ExerciseType.SQUAT)
        val entry = checkNotNull(navigation.sessionEntry)
        navigation.showResult(entry, f.state)
        val snapshot = checkNotNull(navigation.result)
        f.clock.advance(500000)
        assertEquals(65000L, snapshot.durationMs)
        assertEquals(snapshot, navigation.result)
        assertTrue(navigation.finishResult())
        assertFalse(navigation.finishResult())
        assertNull(navigation.result)
        assertEquals(ExerciseDestination.SELECTION, navigation.destination)
        navigation.selectExercise(ExerciseType.PLANK); navigation.continueFromDetail()
        assertNull(navigation.sessionEntry); assertTrue(navigation.startPlankSession())
        assertNull(navigation.result)
        assertNull(navigation.sessionEntry?.goal)
        assertNotSame(entry.viewModelStore, navigation.sessionEntry?.viewModelStore)
    }

    @Test fun unresolvedStatesStayOwnedAndCannotDismissAResultThatDoesNotExist() {
        val navigation = navigation(ExerciseType.SQUAT)
        val entry = checkNotNull(navigation.sessionEntry)
        val state = finished().state
        listOf(WorkoutSessionProgress.SAVE_PENDING, WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE,
            WorkoutSessionProgress.CONTRACT_VIOLATION).forEach {
            assertFalse(navigation.showResult(entry, state.copy(progress = it)))
            assertFalse(navigation.finishResult())
            assertSame(entry, navigation.sessionEntry)
        }
    }
}