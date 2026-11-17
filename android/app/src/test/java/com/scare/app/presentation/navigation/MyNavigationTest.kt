package com.scare.app.presentation.navigation

import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.SessionTestFixture
import org.junit.Assert.*
import org.junit.Test

class MyNavigationTest {
    @Test fun rootRoundTripsAndRepeatedMyNeverCreateSessionOrChangeGoalDraft() {
        val n = ExerciseNavigationViewModel()
        assertEquals(ExerciseDestination.HOME, n.destination)
        repeat(5) {
            assertTrue(n.openMy()); assertEquals(ExerciseDestination.MY, n.destination)
            assertTrue(n.openMy()); assertTrue(n.openHome())
            assertTrue(n.openExerciseSelection()); assertTrue(n.openMy())
            assertTrue(n.openExerciseSelection()); assertTrue(n.openHome())
            assertNull(n.sessionEntry); assertNull(n.result); assertNull(n.selectedExerciseType)
            assertEquals(RepetitionGoalDraft(), n.goalDraft)
        }
    }

    @Test fun myCannotSkipDetailSetupSessionOrReplaceAnyExerciseOwner() {
        ExerciseType.entries.forEach { type ->
            val n = ExerciseNavigationViewModel()
            n.openMy(); n.openExerciseSelection(); n.selectExercise(type)
            assertFalse(n.openMy()); assertEquals(ExerciseDestination.DETAIL, n.destination)
            n.continueFromDetail()
            if (type != ExerciseType.PLANK) {
                assertFalse(n.openMy()); assertEquals(ExerciseDestination.GOAL_SETUP, n.destination)
                n.editRepetitions("12"); n.editSets("4"); n.startRepetitionSession()
            } else {
                assertEquals(ExerciseDestination.PLANK_SETUP, n.destination); assertNull(n.sessionEntry)
                assertFalse(n.openMy()); assertTrue(n.startPlankSession())
            }
            val entry = checkNotNull(n.sessionEntry)
            assertFalse(n.openMy()); assertSame(entry, n.sessionEntry)
            assertEquals(ExerciseDestination.SESSION, n.destination)
            if (type == ExerciseType.PLANK) assertNull(entry.goal)
            else { assertEquals(12, entry.goal?.repetitionsPerSet); assertEquals(4, entry.goal?.setCount) }
            ViewModelStore().also { it.put("navigation", n); it.clear() }
        }
    }

    @Test fun myCannotSkipOrMutateResultAndResultStillFinishesAtSelection() {
        val n = ExerciseNavigationViewModel()
        n.selectHomeExercise(ExerciseType.SQUAT); n.continueFromDetail()
        n.editRepetitions("1"); n.editSets("1"); n.startRepetitionSession()
        val f = SessionTestFixture(1, 1)
        f.start(); f.emit(1)
        assertTrue(n.showResult(checkNotNull(n.sessionEntry), f.state))
        val snapshot = n.result
        assertFalse(n.openMy()); assertSame(snapshot, n.result)
        assertEquals(ExerciseDestination.RESULT, n.destination)
        assertTrue(n.finishResult()); assertEquals(ExerciseDestination.SELECTION, n.destination)
        assertTrue(n.openMy()); assertNull(n.result); assertNull(n.sessionEntry)
    }
}
