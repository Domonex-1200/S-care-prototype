package com.scare.app.presentation.exercise.lunge

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.lunge.LungeAnalyzer
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.session.testQuality
import com.scare.app.session.FakeSessionClock
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.WorkoutSessionProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LungeExerciseViewModelFactoryTest {
    @Test
    fun `factory creates READY without START and initializes only once for a retained ViewModel`() {
        val store = ViewModelStore()
        var configurations = 0
        fun factory() = LungeExerciseViewModelFactory(LungeAnalyzer(testQuality)) {
            configurations++
            it.configureSession(RepetitionWorkoutGoal(ExerciseType.LUNGE, 3, 2), FakeSessionClock(), testQuality)
        }
        try {
            val vm = ViewModelProvider(store, factory())[LungeExerciseViewModel::class.java]
            assertEquals(WorkoutSessionProgress.READY, vm.uiState.session?.progress)
            assertNull(vm.uiState.session?.startedAt)
            vm.onUserEvent(WorkoutUserEvent.START)
            val before = vm.uiState
            repeat(3) {
                assertSame(vm, ViewModelProvider(store, factory())[LungeExerciseViewModel::class.java])
                assertEquals(before, vm.uiState)
            }
            assertEquals(1, configurations)
        } finally {
            store.clear()
        }
    }
}
