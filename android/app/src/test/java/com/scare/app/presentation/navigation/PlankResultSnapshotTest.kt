package com.scare.app.presentation.navigation

import androidx.lifecycle.ViewModel
import com.scare.app.analysis.common.ExerciseSessionStatus
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.plank.PlankAnalyzer
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent.*
import com.scare.app.session.PlankWorkoutGoal
import org.junit.Assert.*
import org.junit.Test

class PlankResultSnapshotTest {
    @Test fun `normal completed hold hands off once captures before cleanup and remains frozen`() {
        val navigation = ExerciseNavigationViewModel()
        navigation.openExerciseSelection(); navigation.selectExercise(ExerciseType.PLANK); navigation.continueFromDetail()
        navigation.editPlankHold("1"); navigation.editPlankSets("1"); navigation.startPlankSession()
        val entry = checkNotNull(navigation.sessionEntry)
        val config = checkNotNull(entry.plankConfig)
        val clock = PlankTestClock()
        val runtime = PlankHoldRuntime(clock, PlankAnalyzer(plankQuality, config.thresholds), config)
        runtime.onUserEvent(START)
        fun feed(time: Long) = runtime.onFrame(plankFrame(time), runtime.captureInput(time))
        feed(1000); assertNull(exerciseResultSnapshot(runtime.snapshot()))
        clock.now = 65000; clock.utc = clock.utc.plusSeconds(65)
        feed(1400); feed(1800); feed(2200)
        val final = runtime.snapshot()
        var cleared = 0
        var atClear: ExerciseResultSnapshot? = null
        entry.viewModelStore.put("resource", object : ViewModel() {
            override fun onCleared() { cleared++; atClear = navigation.result }
        })
        assertFalse(navigation.showPlankResult(entry, final.copy(config = config.copy(goal = PlankWorkoutGoal(2000, 1)))))
        assertTrue(navigation.showPlankResult(entry, final))
        val result = checkNotNull(navigation.result)
        assertEquals(ExerciseResultPerformance.Hold(1000), result.performance)
        assertNull(result.totalRepetitions); assertEquals(1, result.completedSets); assertEquals(65000L, result.durationMs)
        assertSame(result, atClear); assertEquals(1, cleared); assertNull(navigation.sessionEntry)
        assertFalse(navigation.showPlankResult(entry, final)); assertEquals(1, cleared)
        val app = AppNavigationViewModel()
        assertFalse(app.openRecords(navigation)); assertFalse(app.openCoreRoot(navigation, ExerciseDestination.HOME))
        assertSame(result, navigation.result)
        assertNull(exerciseResultSnapshot(final.copy(sessionStatus = ExerciseSessionStatus.CANCELLED)))
        assertNull(exerciseResultSnapshot(final.copy(outcome = null)))
        clock.now = 100000
        assertEquals(result, navigation.result)
        assertTrue(navigation.finishResult()); assertEquals(ExerciseDestination.SELECTION, navigation.destination)
    }
}
