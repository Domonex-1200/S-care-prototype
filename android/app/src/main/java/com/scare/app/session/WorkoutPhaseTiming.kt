package com.scare.app.session

/** Durations measured with the session's monotonic clock. */
data class WorkoutPhaseTiming(val elapsedMs: Long, val activeMs: Long, val activeWithRestMs: Long)

internal fun WorkoutPhaseTiming.withObservedActivity(observedMs: Long): WorkoutPhaseTiming {
    val rest = activeWithRestMs - activeMs
    val active = observedMs.coerceIn(0, elapsedMs - rest)
    return copy(activeMs = active, activeWithRestMs = active + rest)
}

internal class WorkoutPhaseTimer {
    private var transitionMs = 0L
    private var phase = WorkoutSessionProgress.READY
    private var activeMs = 0L
    private var restMs = 0L

    fun transition(elapsedMs: Long, next: WorkoutSessionProgress) {
        val duration = elapsedMs - transitionMs
        when (phase) {
            WorkoutSessionProgress.MEASURING -> activeMs += duration
            WorkoutSessionProgress.RESTING -> restMs += duration
            else -> Unit
        }
        phase = next
        transitionMs = elapsedMs
    }

    fun snapshot(elapsedMs: Long): WorkoutPhaseTiming {
        val current = elapsedMs - transitionMs
        val active = activeMs + if (phase == WorkoutSessionProgress.MEASURING) current else 0L
        val rest = restMs + if (phase == WorkoutSessionProgress.RESTING) current else 0L
        return WorkoutPhaseTiming(elapsedMs, active, active + rest)
    }
}
