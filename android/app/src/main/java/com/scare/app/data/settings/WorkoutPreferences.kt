package com.scare.app.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device defaults for future workouts; an active session always keeps its start snapshot. */
data class WorkoutPreferences(
    val repetitions: Int = 10,
    val sets: Int = 3,
    val plankSeconds: Int = 30,
    val preparationSeconds: Int = 5,
    val speakCountdown: Boolean = true,
    val frontCamera: Boolean = false
) {
    fun bounded() = copy(repetitions = repetitions.coerceIn(1, 100), sets = sets.coerceIn(1, 20),
        plankSeconds = plankSeconds.coerceIn(5, 3600), preparationSeconds = preparationSeconds.coerceIn(3, 10))
}

class WorkoutPreferencesStore(context: Context) {
    private val storage = context.applicationContext.getSharedPreferences("workout_preferences", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(runCatching {
        WorkoutPreferences(storage.getInt("repetitions", 10), storage.getInt("sets", 3),
            storage.getInt("plank_seconds", 30), storage.getInt("preparation_seconds", 5),
            storage.getBoolean("speak_countdown", true), storage.getBoolean("front_camera", false)).bounded()
    }.getOrDefault(WorkoutPreferences()))
    val state = mutable.asStateFlow()
    @Synchronized fun update(change: (WorkoutPreferences) -> WorkoutPreferences) {
        val value = change(mutable.value).bounded()
        mutable.value = value
        storage.edit().putInt("repetitions", value.repetitions).putInt("sets", value.sets)
            .putInt("plank_seconds", value.plankSeconds).putInt("preparation_seconds", value.preparationSeconds)
            .putBoolean("speak_countdown", value.speakCountdown).putBoolean("front_camera", value.frontCamera).apply()
    }
}

object AndroidWorkoutPreferences {
    @Volatile private var instance: WorkoutPreferencesStore? = null
    fun get(context: Context): WorkoutPreferencesStore = instance ?: synchronized(this) {
        instance ?: WorkoutPreferencesStore(context).also { instance = it }
    }
}
