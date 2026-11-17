package com.scare.app.session

import com.scare.app.analysis.common.ExerciseType

data class RepetitionWorkoutGoal(
    val exerciseType: ExerciseType,
    val repetitionsPerSet: Int,
    val setCount: Int
) {
    init {
        require(exerciseType == ExerciseType.SQUAT || exerciseType == ExerciseType.LUNGE ||
            exerciseType == ExerciseType.PUSH_UP
        ) { "A repetition goal supports squat, lunge and push-up only" }
        require(repetitionsPerSet > 0) { "Repetitions per set must be positive" }
        require(setCount > 0) { "Set count must be positive" }
        require(repetitionsPerSet.toLong() * setCount <= Int.MAX_VALUE) {
            "Total goal exceeds the repetition count range"
        }
    }

    val totalRepetitions: Int
        get() = repetitionsPerSet * setCount
}
