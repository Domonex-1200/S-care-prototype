package com.scare.app.presentation.navigation

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.data.settings.WorkoutPreferences
import org.junit.Assert.*
import org.junit.Test

class WorkoutDefaultsNavigationTest {
    @Test fun `new sessions read saved rest duration and auto start for repetition and hold exercises`() {
        for ((type, configured, expected) in listOf(
            Triple(ExerciseType.SQUAT, 12, 12), Triple(ExerciseType.LUNGE, 1, 5),
            Triple(ExerciseType.PUSH_UP, 180, 180), Triple(ExerciseType.PLANK, 40, 40)
        )) {
            var settings = WorkoutPreferences()
            assertFalse(settings.automaticNextSet)
            val nav = ExerciseNavigationViewModel(readPreferences = { settings })
            nav.openExerciseSelection()
            nav.selectExercise(type)
            nav.continueFromDetail()
            settings = settings.copy(restSeconds = configured, automaticNextSet = true)
            if (type == ExerciseType.PLANK) assertTrue(nav.startPlankSession())
            else assertTrue(nav.startRepetitionSession())
            assertEquals(expected, nav.sessionEntry?.restSeconds)
            assertEquals(true, nav.sessionEntry?.automaticNextSet)
            settings = settings.copy(restSeconds = 90, automaticNextSet = false)
            assertEquals(expected, nav.sessionEntry?.restSeconds)
            assertEquals(true, nav.sessionEntry?.automaticNextSet)
        }
    }
    @Test fun `configured defaults populate next exercise and preparation duration`() {
        val nav = ExerciseNavigationViewModel()
        nav.applyWorkoutDefaults(WorkoutPreferences(repetitions = 12, sets = 4, preparationSeconds = 7))
        nav.openExerciseSelection(); nav.selectExercise(ExerciseType.SQUAT)
        assertEquals(RepetitionGoalDraft("12", "4"), nav.goalDraft)
        nav.continueFromDetail(); assertTrue(nav.startRepetitionSession())
        assertEquals(7, nav.sessionEntry?.preparationSeconds)
        assertEquals(12, nav.sessionEntry?.goal?.repetitionsPerSet)
    }
    @Test fun `changing defaults does not mutate selected goals or running session`() {
        val nav = ExerciseNavigationViewModel()
        nav.openExerciseSelection(); nav.selectExercise(ExerciseType.SQUAT); nav.continueFromDetail()
        nav.startRepetitionSession()
        val entry = nav.sessionEntry
        nav.applyWorkoutDefaults(WorkoutPreferences(repetitions = 50, preparationSeconds = 10))
        assertSame(entry, nav.sessionEntry)
        assertEquals(10, entry?.goal?.repetitionsPerSet)
        assertEquals(5, entry?.preparationSeconds)
    }
    @Test fun `plank defaults use hold goal and configured countdown`() {
        val nav = ExerciseNavigationViewModel()
        nav.applyWorkoutDefaults(WorkoutPreferences(plankSeconds = 45, sets = 2, preparationSeconds = 3))
        nav.openExerciseSelection(); nav.selectExercise(ExerciseType.PLANK); nav.continueFromDetail()
        assertEquals(PlankSetupDraft("45", "2"), nav.plankSetupDraft)
        assertTrue(nav.startPlankSession())
        assertEquals(45000L, nav.sessionEntry?.plankConfig?.goal?.holdDurationMsPerSet)
        assertEquals(3, nav.sessionEntry?.preparationSeconds)
    }
    @Test fun `AI coach navigation is mutual exclusive and cannot discard live exercise`() {
        val nav = ExerciseNavigationViewModel(); val app = AppNavigationViewModel()
        assertTrue(app.openAiCoach(nav)); assertTrue(app.isAiCoachOpen); assertFalse(app.isRecordsOpen)
        app.openRecords(nav); assertFalse(app.isAiCoachOpen); assertTrue(app.isRecordsOpen)
        app.openAiCoach(nav); app.openCoreRoot(nav, ExerciseDestination.SELECTION)
        assertFalse(app.isAiCoachOpen)
        nav.selectExercise(ExerciseType.SQUAT); nav.continueFromDetail(); nav.startRepetitionSession()
        assertFalse(app.openAiCoach(nav)); assertFalse(app.isAiCoachOpen)
        assertNotNull(nav.sessionEntry)
    }
    @Test fun `settings bounds always fit record storage contract`() {
        val bounded = WorkoutPreferences(repetitions = Int.MAX_VALUE, sets = Int.MAX_VALUE,
            plankSeconds = Int.MAX_VALUE, preparationSeconds = Int.MAX_VALUE).bounded()
        assertTrue(RepetitionGoalDraft(bounded.repetitions.toString(), bounded.sets.toString()).isValid)
        assertTrue(PlankSetupDraft(bounded.plankSeconds.toString(), bounded.sets.toString()).isValid)
        assertEquals(10, bounded.preparationSeconds)
        assertEquals(3, WorkoutPreferences(preparationSeconds = -1).bounded().preparationSeconds)
    }
}
