package com.scare.app.presentation.exercise.lunge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scare.app.analysis.lunge.LungeAnalyzer

class LungeExerciseViewModelFactory(
    private val analyzer: LungeAnalyzer,
    private val initializeSession: (LungeExerciseViewModel) -> Unit = {}
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LungeExerciseViewModel::class.java)) {
            return LungeExerciseViewModel(analyzer).also(initializeSession) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
