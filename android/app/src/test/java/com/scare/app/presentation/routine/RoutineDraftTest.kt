package com.scare.app.presentation.routine

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.routine.*
import com.scare.app.session.PlankWorkoutGoal
import com.scare.app.session.RepetitionWorkoutGoal
import org.junit.Assert.*
import org.junit.Test

class RoutineDraftTest {
    @Test fun repeatedExercisesHaveIndependentDraftKeysAcrossReorderingAndRemoval() {
        val first = RoutineDraft().add(ExerciseType.SQUAT).add(ExerciseType.SQUAT).add(ExerciseType.PLANK)
        val a = first.items[0].localKey
        val b = first.items[1].localKey
        val reordered = first.update(b, target = "12").move(b, -1)
        assertEquals(listOf(b, a, first.items[2].localKey), reordered.items.map { it.localKey })
        assertEquals("12", reordered.items.first().target)
        assertEquals("", first.items[1].target)
        val replaced = reordered.remove(a).add(ExerciseType.SQUAT)
        assertFalse(replaced.items.any { it.localKey == a })
        assertTrue(replaced.items.all { it.retainedRoutineItemId == null })
    }

    @Test fun repeatAndHoldGoalsReuseDomainOverflowAndPositiveValidation() {
        val rep = RoutineDraftItem(1, ExerciseType.SQUAT, "10", "2", "0")
        assertEquals(RoutineGoal.Repetition(RepetitionWorkoutGoal(ExerciseType.SQUAT, 10, 2)), rep.goal)
        assertNull(rep.copy(target = Int.MAX_VALUE.toString()).goal)
        assertNull(rep.copy(target = "0").goal)
        assertNull(rep.copy(sets = "0").goal)
        val hold = rep.copy(exerciseType = ExerciseType.PLANK, target = "1.125")
        assertEquals(RoutineGoal.Hold(PlankWorkoutGoal(1125, 2)), hold.goal)
        assertNull(hold.copy(target = millisecondsInput(Long.MAX_VALUE)).goal)
    }

    @Test fun restSecondsAreExactAndRejectNegativeOverflowAndSubMillisecondValues() {
        val row = RoutineDraftItem(1, ExerciseType.PLANK, restSeconds = "0.125")
        assertEquals(125L, row.restAfterMs)
        assertEquals(Long.MAX_VALUE, row.copy(restSeconds = millisecondsInput(Long.MAX_VALUE)).restAfterMs)
        listOf("", "-1", "1e3", "0.0001", "9223372036854775.808").forEach {
            assertNull(row.copy(restSeconds = it).restAfterMs)
        }
    }

    @Test fun editingKeepsServerItemIdentityButCopyUsesOnlyLocalKeys() {
        val row = RoutineItem("00000000-0000-0000-0000-000000000001", 1,
            RoutineGoal.Hold(PlankWorkoutGoal(1001, 2)), 2501)
        val personal = RoutineListing.Personal(RoutineDefinition.create(1, 7, "개인", listOf(row)))
        val template = RoutineListing.Template(RoutineTemplate.create(1, 8, "기본", listOf(row)))
        val edit = RoutineDraft.from(personal)
        val copy = RoutineDraft.from(template)
        assertEquals(row.routineItemId, edit.items.single().retainedRoutineItemId)
        assertEquals(7L, (edit.source as RoutineListing.Personal).value.revision)
        assertNull(copy.items.single().retainedRoutineItemId)
        assertEquals("1.001", copy.items.single().target)
        assertEquals("2.501", copy.items.single().restSeconds)
        assertTrue(copy.isValid)
        assertFalse(edit.differsFrom(edit.copy()))
        assertTrue(edit.copy(name = "수정").differsFrom(edit))
        assertEquals("개인", personal.name)
    }

    @Test fun saveIntentRequiresNameAtLeastOneItemAndAllFields() {
        val draft = RoutineDraft(name = "루틴").add(ExerciseType.PUSH_UP)
        assertFalse(draft.isValid)
        val valid = draft.update(1, target = "3", sets = "2", rest = "0")
        assertTrue(valid.isValid)
        assertFalse(valid.copy(name = " ").isValid)
        assertFalse(valid.remove(1).isValid)
    }
}
