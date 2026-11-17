package com.scare.app.presentation.exercise.pushup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scare.app.analysis.pushup.PushUpAnalyzer

class PushUpExerciseViewModelFactory(
    private val analyzer: PushUpAnalyzer,
    private val initializeSession: (PushUpExerciseViewModel) -> Unit = {}
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(PushUpExerciseViewModel::class.java)) {
            return PushUpExerciseViewModel(analyzer).also(initializeSession) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
