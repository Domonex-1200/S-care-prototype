package com.scare.app.presentation.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.*
import org.junit.Test

class ExerciseNavigationViewModelTest {
    private fun selectionNavigation() = ExerciseNavigationViewModel().also { check(it.openExerciseSelection()) }
    private fun startSession(navigation: ExerciseNavigationViewModel, type: ExerciseType) {
        assertTrue(navigation.selectExercise(type))
        assertTrue(navigation.continueFromDetail())
        if (type != ExerciseType.PLANK) assertTrue(navigation.startRepetitionSession()) else assertTrue(navigation.startPlankSession())
    }
    private class Resource : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }

    @Test fun `initial destination is home with no session store`() {
        val navigation = ExerciseNavigationViewModel()
        assertEquals(ExerciseDestination.HOME, navigation.destination)
        assertNull(navigation.sessionEntry)
    }

    @Test fun `selection cannot silently replace any existing entry`() {
        val navigation = selectionNavigation()
        assertTrue(navigation.selectExercise(ExerciseType.SQUAT))
        val original = navigation.sessionEntry
        ExerciseType.entries.forEach { assertFalse(navigation.selectExercise(it)) }
        assertSame(original, navigation.sessionEntry)
    }

    @Test fun `detail and setup own no session and back does not allocate one`() {
        val navigation = selectionNavigation()
        assertTrue(navigation.selectExercise(ExerciseType.SQUAT))
        assertEquals(ExerciseDestination.DETAIL, navigation.destination)
        assertNull(navigation.sessionEntry)
        assertTrue(navigation.continueFromDetail())
        assertEquals(ExerciseDestination.GOAL_SETUP, navigation.destination)
        assertEquals(RepetitionGoalDraft("10", "3"), navigation.goalDraft)
        assertNull(navigation.sessionEntry)
        assertTrue(navigation.backBeforeSession())
        assertEquals(ExerciseDestination.DETAIL, navigation.destination)
        assertTrue(navigation.backBeforeSession())
        assertEquals(ExerciseDestination.SELECTION, navigation.destination)
        assertNull(navigation.sessionEntry)
    }

    @Test fun `invalid start never allocates an owner`() {
        val navigation = selectionNavigation()
        navigation.selectExercise(ExerciseType.LUNGE)
        assertFalse(navigation.startRepetitionSession())
        navigation.continueFromDetail()
        listOf("", "0", "-1", "1.5", "abc", "2147483648").forEach {
            navigation.editRepetitions(it)
            assertFalse(navigation.startRepetitionSession())
            assertNull(navigation.sessionEntry)
        }
        navigation.editRepetitions(Int.MAX_VALUE.toString())
        navigation.editSets("2")
        assertFalse(navigation.startRepetitionSession())
        assertNull(navigation.sessionEntry)
    }

    @Test fun `validated goal is frozen and start cannot replace entry`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            val navigation = selectionNavigation()
            navigation.selectExercise(type)
            navigation.continueFromDetail()
            navigation.editRepetitions("12")
            navigation.editSets("4")
            assertTrue(navigation.startRepetitionSession())
            val entry = checkNotNull(navigation.sessionEntry)
            assertEquals(com.scare.app.session.RepetitionWorkoutGoal(type, 12, 4), entry.goal)
            navigation.editRepetitions("99")
            navigation.editSets("99")
            assertFalse(navigation.startRepetitionSession())
            assertFalse(navigation.continueFromDetail())
            assertFalse(navigation.backBeforeSession())
            assertSame(entry, navigation.sessionEntry)
            assertEquals(12, entry.goal?.repetitionsPerSet)
            assertEquals(4, entry.goal?.setCount)
        }
    }

    @Test fun `squat always starts with a side camera requirement`() {
        val squat = selectionNavigation()
        assertTrue(squat.selectExercise(ExerciseType.SQUAT))
        assertTrue(squat.continueFromDetail())
        assertFalse(squat.startRepetitionSession(CameraView.FRONT))
        assertFalse(squat.startRepetitionSession(CameraView.OBLIQUE))
        assertTrue(squat.startRepetitionSession())
        assertEquals(CameraView.SIDE, checkNotNull(squat.sessionEntry).selectedView)
    }

    @Test fun `plank requires setup before owner allocation and has no repetition goal`() {
        val navigation = selectionNavigation()
        navigation.selectExercise(ExerciseType.PLANK)
        assertNull(navigation.sessionEntry)
        navigation.continueFromDetail()
        assertEquals(ExerciseDestination.PLANK_SETUP, navigation.destination)
        assertNull(navigation.sessionEntry)
        assertTrue(navigation.startPlankSession())
        assertEquals(ExerciseDestination.SESSION, navigation.destination)
        assertEquals(ExerciseType.PLANK, navigation.sessionEntry?.exerciseType)
        assertNull(navigation.sessionEntry?.goal)
        assertFalse(navigation.startRepetitionSession())
    }
    @Test fun `active unknown and conflicting sessions cannot be removed`() {
        val navigation = selectionNavigation()
        startSession(navigation, ExerciseType.PLANK)
        val original = navigation.sessionEntry
        assertFalse(navigation.returnToSelection(ExerciseSessionStatus.ACTIVE))
        assertFalse(navigation.returnToSelection(null))
        assertFalse(navigation.returnToSelection(ExerciseSessionStatus.CANCELLED, hasSaveConflict = true))
        assertSame(original, navigation.sessionEntry)
    }

    @Test fun `safe return clears old owner and next entry has a fresh store`() {
        listOf(ExerciseSessionStatus.IDLE, ExerciseSessionStatus.COMPLETED, ExerciseSessionStatus.CANCELLED)
            .forEach { status ->
                val navigation = selectionNavigation()
                startSession(navigation, ExerciseType.LUNGE)
                val original = checkNotNull(navigation.sessionEntry)
                val resource = Resource()
                original.viewModelStore.put("resource", resource)
                assertTrue(navigation.returnToSelection(status))
                assertTrue(resource.cleared)
                assertNull(navigation.sessionEntry)
                startSession(navigation, ExerciseType.LUNGE)
                assertNotSame(original.viewModelStore, navigation.sessionEntry?.viewModelStore)
            }
    }

    @Test fun `clearing navigation owner clears exercise owner`() {
        val navigation = selectionNavigation()
        startSession(navigation, ExerciseType.PUSH_UP)
        val resource = Resource()
        checkNotNull(navigation.sessionEntry).viewModelStore.put("resource", resource)
        val store = ViewModelStore()
        store.put("navigation", navigation)
        store.clear()
        assertTrue(resource.cleared)
    }

    @Test fun `back reuses confirmations and blocks unresolved states`() {
        listOf(WorkoutSessionProgress.PREPARING, WorkoutSessionProgress.MEASURING,
            WorkoutSessionProgress.PAUSED, WorkoutSessionProgress.RESTING).forEach {
            assertEquals(WorkoutUserEvent.REQUEST_EXIT, exerciseBackEvent(it))
        }
        assertEquals(WorkoutUserEvent.CONTINUE_WORKOUT, exerciseBackEvent(WorkoutSessionProgress.EXIT_CONFIRMING))
        assertEquals(WorkoutUserEvent.CANCEL_DISCARD, exerciseBackEvent(WorkoutSessionProgress.DISCARD_CONFIRMING))
        listOf(WorkoutSessionProgress.SAVE_PENDING, WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE,
            WorkoutSessionProgress.CONTRACT_VIOLATION).forEach { assertNull(exerciseBackEvent(it)) }
    }
    @Test fun `all exercise guides preserve back preparation routing and allocate no runtime`() {
        ExerciseType.entries.forEach { type ->
            val navigation = selectionNavigation()
            assertTrue(navigation.selectExercise(type))
            assertEquals(ExerciseDestination.DETAIL, navigation.destination)
            assertEquals(type, navigation.selectedExerciseType)
            assertTrue(navigation.backBeforeSession())
            assertEquals(ExerciseDestination.SELECTION, navigation.destination)
            assertNull(navigation.selectedExerciseType)
            assertTrue(navigation.selectExercise(type))
            assertTrue(navigation.continueFromDetail())
            assertEquals(if (type == ExerciseType.PLANK) ExerciseDestination.PLANK_SETUP else ExerciseDestination.GOAL_SETUP,
                navigation.destination)
            assertNull(navigation.sessionEntry)
            assertTrue(navigation.backBeforeSession())
            assertEquals(ExerciseDestination.DETAIL, navigation.destination)
            assertEquals(type, navigation.selectedExerciseType)
            assertNull(navigation.sessionEntry)
        }
    }
}
