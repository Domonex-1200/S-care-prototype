package com.scare.app.presentation.navigation

import com.scare.app.analysis.common.ExerciseType
import org.junit.Assert.*
import org.junit.Test

class AppNavigationViewModelTest {
    @Test fun `initial home and root round trips allocate no exercise resources`() {
        val app = AppNavigationViewModel()
        val core = ExerciseNavigationViewModel()
        assertFalse(app.isRecordsOpen)
        assertEquals(ExerciseDestination.HOME, core.destination)
        listOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY).forEach { root ->
            assertTrue(app.openCoreRoot(core, root))
            assertTrue(app.openRecords(core))
            assertTrue(app.openRecords(core))
            assertNull(core.sessionEntry); assertNull(core.result)
            assertTrue(app.openCoreRoot(core, root))
            assertFalse(app.isRecordsOpen); assertEquals(root, core.destination)
        }
    }
    @Test fun `management replaces other app roots without creating an exercise session`() {
        val core = ExerciseNavigationViewModel()
        val app = AppNavigationViewModel()
        assertTrue(app.openRecords(core))
        assertTrue(app.openManagement(core))
        assertTrue(app.isManagementOpen)
        assertFalse(app.isRecordsOpen)
        assertNull(core.sessionEntry)
        assertTrue(app.openAiCoach(core))
        assertFalse(app.isManagementOpen)
        assertTrue(app.openManagement(core))
        assertFalse(app.isAiCoachOpen)
        assertTrue(app.openCoreRoot(core, ExerciseDestination.SELECTION))
        assertFalse(app.isManagementOpen)
    }

    @Test fun `detail setup and live sessions cannot be bypassed by any root API`() {
        val core = ExerciseNavigationViewModel()
        val app = AppNavigationViewModel()
        core.openExerciseSelection(); core.selectExercise(ExerciseType.SQUAT)
        fun assertBlocked() {
            val destination = core.destination
            val entry = core.sessionEntry
            assertFalse(app.openRecords(core))
            assertFalse(app.openManagement(core))
            listOf(ExerciseDestination.HOME, ExerciseDestination.SELECTION, ExerciseDestination.MY).forEach {
                assertFalse(app.openCoreRoot(core, it))
            }
            assertEquals(destination, core.destination); assertSame(entry, core.sessionEntry)
        }
        assertBlocked()
        core.continueFromDetail(); assertBlocked()
        core.startRepetitionSession(); assertBlocked()
    }
    @Test fun `app root API rejects nested exercise destinations`() {
        val core = ExerciseNavigationViewModel(); val app = AppNavigationViewModel()
        app.openRecords(core)
        listOf(ExerciseDestination.DETAIL, ExerciseDestination.GOAL_SETUP,
            ExerciseDestination.SESSION, ExerciseDestination.RESULT).forEach {
            assertFalse(app.openCoreRoot(core, it)); assertTrue(app.isRecordsOpen)
        }
        assertEquals(ExerciseDestination.HOME, core.destination); assertNull(core.sessionEntry)
    }
}