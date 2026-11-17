package com.scare.app.session

import com.scare.app.analysis.common.ExerciseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RepetitionWorkoutGoalTest {
    @Test
    fun `nonpositive repetitions and sets are rejected`() {
        listOf(0, -1, Int.MIN_VALUE).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                RepetitionWorkoutGoal(ExerciseType.SQUAT, value, 1)
            }
            assertThrows(IllegalArgumentException::class.java) {
                RepetitionWorkoutGoal(ExerciseType.SQUAT, 1, value)
            }
        }
    }

    @Test
    fun `only squat lunge and pushup support repetition goals`() {
        listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).forEach { type ->
            assertEquals(30, RepetitionWorkoutGoal(type, 10, 3).totalRepetitions)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RepetitionWorkoutGoal(ExerciseType.PLANK, 10, 3)
        }
    }

    @Test
    fun `total goal cannot overflow Int`() {
        assertThrows(IllegalArgumentException::class.java) {
            RepetitionWorkoutGoal(ExerciseType.SQUAT, Int.MAX_VALUE, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RepetitionWorkoutGoal(ExerciseType.SQUAT, 65_536, 65_536)
        }
        assertEquals(
            Int.MAX_VALUE,
            RepetitionWorkoutGoal(ExerciseType.SQUAT, Int.MAX_VALUE, 1).totalRepetitions
        )
    }
}
