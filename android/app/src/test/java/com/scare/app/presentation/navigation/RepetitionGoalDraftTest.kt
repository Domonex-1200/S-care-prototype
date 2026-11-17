package com.scare.app.presentation.navigation

import org.junit.Assert.*
import org.junit.Test

class RepetitionGoalDraftTest {
    @Test fun `defaults are ten repetitions and three sets`() {
        assertEquals(RepetitionGoalDraft("10", "3"), RepetitionGoalDraft())
    }

    @Test fun `positive inputs and maximum total are valid`() {
        listOf("1" to "1", "10" to "3", "2000" to "1").forEach { (reps, sets) ->
            assertTrue(RepetitionGoalDraft(reps, sets).isValid)
        }
    }

    @Test fun `invalid text is preserved with no coercion in either field`() {
        listOf("", "0", "-1", "1.5", "abc", "2147483648", " 1", "+1").forEach { text ->
            listOf(RepetitionGoalDraft(text, "3"), RepetitionGoalDraft("10", text)).forEach { draft ->
                assertFalse(draft.isValid)
                assertFalse(draft.canAdjustRepetitions(-1))
                assertFalse(draft.canAdjustRepetitions(1))
                assertFalse(draft.canAdjustSets(-1))
                assertFalse(draft.canAdjustSets(1))
                assertEquals(draft, draft.adjustRepetitions(1))
                assertEquals(draft, draft.adjustSets(-1))
            }
            assertEquals(text, RepetitionGoalDraft(text, "3").repetitions)
            assertEquals(text, RepetitionGoalDraft("10", text).sets)
        }
    }

    @Test fun `product overflow uses wide arithmetic and blocks start and steppers`() {
        val draft = RepetitionGoalDraft("2147483647", "2")
        assertTrue(draft.hasProductOverflow)
        assertFalse(draft.isValid)
        assertFalse(draft.canAdjustRepetitions(1))
        assertFalse(draft.canAdjustSets(-1))
    }

    @Test fun `one blocks decrement and valid values change by one`() {
        val one = RepetitionGoalDraft("1", "1")
        assertFalse(one.canAdjustRepetitions(-1))
        assertFalse(one.canAdjustSets(-1))
        assertTrue(one.canAdjustRepetitions(1))
        assertTrue(one.canAdjustSets(1))
        assertEquals(RepetitionGoalDraft("2", "1"), one.adjustRepetitions(1))
        assertEquals(RepetitionGoalDraft("1", "2"), one.adjustSets(1))
        assertEquals(RepetitionGoalDraft("9", "3"), RepetitionGoalDraft().adjustRepetitions(-1))
        assertEquals(RepetitionGoalDraft("10", "2"), RepetitionGoalDraft().adjustSets(-1))
    }

    @Test fun `increments respect server measurement limits`() {
        val max = RepetitionGoalDraft("2000", "1")
        assertTrue(max.isValid)
        assertFalse(max.canAdjustRepetitions(1))
        assertFalse(max.canAdjustSets(1))
        assertTrue(max.canAdjustRepetitions(-1))
        assertTrue(RepetitionGoalDraft("999", "1").canAdjustRepetitions(1))
        assertFalse(RepetitionGoalDraft("1073741823", "2").canAdjustRepetitions(1))
    }

    @Test fun `only single step adjustments are accepted`() {
        assertEquals(RepetitionGoalDraft(), RepetitionGoalDraft().adjustRepetitions(2))
        assertEquals(RepetitionGoalDraft(), RepetitionGoalDraft().adjustSets(0))
    }
}
