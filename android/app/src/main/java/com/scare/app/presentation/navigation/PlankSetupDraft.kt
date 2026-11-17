package com.scare.app.presentation.navigation

import com.scare.app.presentation.exercise.plank.PlankSessionConfig
import com.scare.app.session.PlankWorkoutGoal

/** Figma defaults: 30 seconds x 3 sets. Custom sensitivity mapping is deliberately unresolved. */
data class PlankSetupDraft(val holdSeconds: String = "30", val sets: String = "3") {
    val secondsValue: Long? get() = positiveLong(holdSeconds)
    val setsValue: Int? get() = positiveLong(sets)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
    val hasProductOverflow: Boolean get() = secondsValue?.let { seconds ->
        seconds > Long.MAX_VALUE / 1000 || setsValue?.let { seconds > Long.MAX_VALUE / 1000 / it } == true
    } ?: false
    val isValid: Boolean get() = secondsValue != null && setsValue != null && !hasProductOverflow &&
        setsValue!! <= 100 && secondsValue!! <= 86_400L / setsValue!!
    fun configOrNull(): PlankSessionConfig? = if (isValid) PlankSessionConfig(
        PlankWorkoutGoal(checkNotNull(secondsValue) * 1000, checkNotNull(setsValue))) else null
    fun adjustHold(delta: Int) = adjusted(holdSeconds, delta)?.let { copy(holdSeconds = it) }?.takeIf { it.isValid } ?: this
    fun adjustSets(delta: Int) = adjusted(sets, delta)?.let { copy(sets = it) }?.takeIf { it.isValid } ?: this
    private fun adjusted(text: String, delta: Int): String? {
        if (delta != -1 && delta != 1) return null
        val value = positiveLong(text) ?: return null
        if (delta == 1 && value == Long.MAX_VALUE || delta == -1 && value == 1L) return null
        return (value + delta).toString()
    }
    private fun positiveLong(text: String): Long? = text.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
        ?.toLongOrNull()?.takeIf { it > 0 }
}