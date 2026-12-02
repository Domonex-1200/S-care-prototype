package com.scare.app.presentation.navigation

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.session.PlankWorkoutGoal
import org.junit.Assert.*
import org.junit.Test

class PlankSetupNavigationTest {
    private fun setup() = ExerciseNavigationViewModel().also {
        it.openExerciseSelection(); it.selectExercise(ExerciseType.PLANK); it.continueFromDetail()
    }
    @Test fun `setup and custom never allocate owner root cannot bypass and back preserves draft`() {
        val n = setup(); val app = AppNavigationViewModel()
        assertEquals(ExerciseDestination.PLANK_SETUP, n.destination); assertNull(n.sessionEntry)
        assertFalse(app.openRecords(n)); assertFalse(n.openHome()); assertFalse(n.openMy()); assertFalse(n.openExerciseSelection())
        n.editPlankHold("45"); n.openPlankCustomCriteria()
        assertNull(n.sessionEntry); assertFalse(n.startPlankSession()); assertFalse(app.openRecords(n))
        n.backBeforeSession(); assertEquals("45", n.plankSetupDraft.holdSeconds)
        n.backBeforeSession(); assertEquals(ExerciseDestination.DETAIL, n.destination)
        n.continueFromDetail(); assertEquals("45", n.plankSetupDraft.holdSeconds)
        n.backBeforeSession(); n.backBeforeSession(); n.selectExercise(ExerciseType.PLANK)
        assertEquals(PlankSetupDraft(), n.plankSetupDraft)
    }
    @Test fun `start freezes goal and default criteria once and later edits cannot mutate it`() {
        val n = setup(); n.editPlankHold("40"); n.editPlankSets("2")
        assertTrue(n.startPlankSession())
        val entry = checkNotNull(n.sessionEntry)
        assertNull(entry.goal)
        assertEquals(PlankWorkoutGoal(40000, 2), entry.plankConfig?.goal)
        assertEquals(PlankThresholds.CAMERA_PILOT, entry.plankConfig?.thresholds)
        n.editPlankHold("1"); n.editPlankSets("1")
        assertFalse(n.startPlankSession()); assertSame(entry, n.sessionEntry)
        assertEquals(40000L, entry.plankConfig?.goal?.holdDurationMsPerSet)
    }
    @Test fun `invalid raw numeric text and product overflow cannot start`() {
        listOf("", "0", "-1", "1.5", "abc", "9223372036854775808").forEach { text ->
            assertFalse(PlankSetupDraft(holdSeconds = text).isValid)
            assertFalse(PlankSetupDraft(sets = text).isValid)
        }
        assertFalse(PlankSetupDraft(holdSeconds = Long.MAX_VALUE.toString()).isValid)
        assertFalse(PlankSetupDraft(holdSeconds = (Long.MAX_VALUE / 1000).toString(), sets = "2").isValid)
        assertFalse(PlankSetupDraft(sets = "2147483648").isValid)
        val n = setup(); n.editPlankHold("0"); assertFalse(n.startPlankSession()); assertNull(n.sessionEntry)
        assertThrows(IllegalArgumentException::class.java) { PlankWorkoutGoal(Long.MAX_VALUE, 2) }
        assertThrows(IllegalArgumentException::class.java) { PlankWorkoutGoal(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { PlankWorkoutGoal(1, 0) }
    }
    @Test fun `steppers preserve invalid input and never overflow`() {
        val draft = PlankSetupDraft()
        assertEquals("31", draft.adjustHold(1).holdSeconds)
        assertEquals("2", draft.adjustSets(-1).sets)
        assertEquals(PlankSetupDraft("bad"), PlankSetupDraft("bad").adjustHold(1))
        assertEquals(PlankSetupDraft("1", "1"), PlankSetupDraft("1", "1").adjustHold(-1))
        assertEquals(PlankSetupDraft("1", "1"), PlankSetupDraft("1", "1").adjustSets(-1))
    }
}