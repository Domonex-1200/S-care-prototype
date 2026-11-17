package com.scare.app.presentation.exercise.plank

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class PlankExerciseViewModelFactory(
    private val initializeSession: (PlankExerciseViewModel) -> Unit = {}
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(PlankExerciseViewModel::class.java)) {
            return PlankExerciseViewModel().also(initializeSession) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
