package com.scare.app.presentation.navigation

/** Editable product input. It never owns or changes a running workout goal. */
data class RepetitionGoalDraft(val repetitions: String = "10", val sets: String = "3") {
    val repetitionsValue: Int? get() = positiveInt(repetitions)
    val setsValue: Int? get() = positiveInt(sets)
    val hasProductOverflow: Boolean
        get() = repetitionsValue != null && setsValue != null &&
            repetitionsValue!!.toLong() * setsValue!! > Int.MAX_VALUE
    val isValid: Boolean get() = repetitionsValue != null && setsValue != null && !hasProductOverflow &&
        setsValue!! <= 100 && repetitionsValue!!.toLong() * setsValue!! <= 2000

    fun canAdjustRepetitions(delta: Int): Boolean = isValid && delta in listOf(-1, 1) && repetitionsValue?.let { next -> copy(repetitions = (next.toLong() + delta).toString()).isValid } == true
    fun canAdjustSets(delta: Int): Boolean = isValid && delta in listOf(-1, 1) && setsValue?.let { next -> copy(sets = (next.toLong() + delta).toString()).isValid } == true
    fun adjustRepetitions(delta: Int): RepetitionGoalDraft =
        if (canAdjustRepetitions(delta)) copy(repetitions = (repetitionsValue!! + delta).toString()) else this
    fun adjustSets(delta: Int): RepetitionGoalDraft =
        if (canAdjustSets(delta)) copy(sets = (setsValue!! + delta).toString()) else this

    private fun positiveInt(text: String): Int? =
        text.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
            ?.toIntOrNull()?.takeIf { it >= 1 }
}
