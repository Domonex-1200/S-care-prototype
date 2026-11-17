package com.scare.app.presentation.exercise.squat

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.squat.SquatAnalyzer
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.testQuality
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SquatExerciseViewModelFactoryTest {
    @Test
    fun `factory configures READY without starting the session`() {
        val store = ViewModelStore()
        try {
            val goal = RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2)
            val factory = SquatExerciseViewModelFactory(SquatAnalyzer(testQuality)) {
                it.configureSession(goal, FakeSessionClock(), testQuality)
            }
            val vm = ViewModelProvider(store, factory)[SquatExerciseViewModel::class.java]
            assertEquals(goal, vm.uiState.session?.goal)
            assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
            assertNull(vm.uiState.session?.startedAt)
            assertNull(vm.capturePoseInput(10))
        } finally {
            store.clear()
        }
    }

    @Test
    fun `repeated lookups and recreated factories keep the active session in the retained store`() {
        val store = ViewModelStore()
        val clock = FakeSessionClock()
        var configurations = 0
        fun factory() = SquatExerciseViewModelFactory(SquatAnalyzer(testQuality)) {
            configurations++
            it.configureSession(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2), clock, testQuality)
        }
        try {
            val vm = ViewModelProvider(store, factory())[SquatExerciseViewModel::class.java]
            vm.onUserEvent(WorkoutUserEvent.START)
            val started = vm.uiState.session
            repeat(3) {
                assertSame(vm, ViewModelProvider(store, factory())[SquatExerciseViewModel::class.java])
                assertEquals(started, vm.uiState.session)
            }
            vm.onUserEvent(WorkoutUserEvent.PAUSE)
            assertSame(vm, ViewModelProvider(store, factory())[SquatExerciseViewModel::class.java])
            assertEquals(WorkoutSessionProgress.PAUSED, vm.uiState.session?.progress)
            assertEquals(1, configurations)
        } finally {
            store.clear()
        }
    }
}
