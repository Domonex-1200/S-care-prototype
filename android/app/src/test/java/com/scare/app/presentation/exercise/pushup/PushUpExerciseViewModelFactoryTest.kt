package com.scare.app.presentation.exercise.pushup

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.pushup.PushUpAnalyzer
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.testQuality
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PushUpExerciseViewModelFactoryTest {
    @Test
    fun `factory configures READY once and a retained active session is never replaced`() {
        val store = ViewModelStore()
        var configurations = 0
        fun factory() = PushUpExerciseViewModelFactory(PushUpAnalyzer(testQuality)) {
            configurations++
            it.configureSession(RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 3, 2), FakeSessionClock(), testQuality)
        }
        try {
            val vm = ViewModelProvider(store, factory())[PushUpExerciseViewModel::class.java]
            assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
            assertNull(vm.uiState.session?.startedAt)
            vm.onUserEvent(WorkoutUserEvent.START)
            val before = vm.uiState
            repeat(3) {
                assertSame(vm, ViewModelProvider(store, factory())[PushUpExerciseViewModel::class.java])
                assertEquals(before, vm.uiState)
            }
            assertEquals(1, configurations)
        } finally {
            store.clear()
        }
    }
}
