package com.scare.app.presentation.exercise.squat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scare.app.analysis.squat.SquatAnalyzer

class SquatExerciseViewModelFactory(
    private val analyzer: SquatAnalyzer,
    private val initializeSession: (SquatExerciseViewModel) -> Unit = {}
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        modelClass: Class<T>
    ): T {

        if (
            modelClass.isAssignableFrom(
                SquatExerciseViewModel::class.java
            )
        ) {
            return SquatExerciseViewModel(
                analyzer = analyzer
            ).also(initializeSession) as T
        }

        throw IllegalArgumentException(
            "Unknown ViewModel class: ${modelClass.name}"
        )
    }
}
