package com.scare.app.presentation.navigation

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.session.SessionTestFixture
import org.junit.Assert.*
import org.junit.Test

class HomeNavigationTest {
    @Test fun initialHomeAndRepeatedRootNavigationNeverAllocateSessionState() {
        val navigation = ExerciseNavigationViewModel()
        assertEquals(ExerciseDestination.HOME, navigation.destination)
        repeat(5) {
            assertTrue(navigation.openExerciseSelection())
            assertEquals(ExerciseDestination.SELECTION, navigation.destination)
            assertTrue(navigation.openHome())
            assertEquals(ExerciseDestination.HOME, navigation.destination)
            assertNull(navigation.sessionEntry); assertNull(navigation.result)
            assertNull(navigation.selectedExerciseType)
            assertEquals(RepetitionGoalDraft(), navigation.goalDraft)
        }
    }

    @Test fun everyHomeShortcutOpensOnlyItsDetailWithoutGoalOrSessionOwner() {
        ExerciseType.entries.forEach { type ->
            val navigation = ExerciseNavigationViewModel()
            assertTrue(navigation.selectHomeExercise(type))
            assertEquals(ExerciseDestination.DETAIL, navigation.destination)
            assertEquals(type, navigation.selectedExerciseType)
            assertNull(navigation.sessionEntry); assertNull(navigation.result)
            assertFalse(navigation.selectHomeExercise(type))
            assertFalse(navigation.openHome()); assertFalse(navigation.openExerciseSelection())
            assertTrue(navigation.backBeforeSession())
            assertEquals(ExerciseDestination.SELECTION, navigation.destination)
        }
    }

    @Test fun rootNavigationCannotBypassSetupOrAnActiveSession() {
        val navigation = ExerciseNavigationViewModel()
        navigation.selectHomeExercise(ExerciseType.SQUAT)
        navigation.continueFromDetail()
        assertFalse(navigation.openHome()); assertFalse(navigation.openExerciseSelection())
        navigation.editRepetitions("12"); navigation.editSets("4")
        assertTrue(navigation.startRepetitionSession())
        val entry = navigation.sessionEntry
        assertFalse(navigation.openHome()); assertFalse(navigation.openExerciseSelection())
        assertSame(entry, navigation.sessionEntry)
        assertEquals(12, entry?.goal?.repetitionsPerSet)
        assertEquals(4, entry?.goal?.setCount)
    }

    @Test fun resultStillReturnsToSelectionAndRootTabsCannotSkipResult() {
        val navigation = ExerciseNavigationViewModel()
        navigation.selectHomeExercise(ExerciseType.SQUAT); navigation.continueFromDetail()
        navigation.editRepetitions("1"); navigation.editSets("1"); navigation.startRepetitionSession()
        val f = SessionTestFixture(1, 1)
        f.start(); f.emit(1)
        assertTrue(navigation.showResult(checkNotNull(navigation.sessionEntry), f.state))
        val result = navigation.result
        assertFalse(navigation.openHome()); assertFalse(navigation.openExerciseSelection())
        assertSame(result, navigation.result)
        assertTrue(navigation.finishResult())
        assertEquals(ExerciseDestination.SELECTION, navigation.destination)
        assertNull(navigation.result); assertNull(navigation.sessionEntry)
        assertTrue(navigation.openHome())
    }
}