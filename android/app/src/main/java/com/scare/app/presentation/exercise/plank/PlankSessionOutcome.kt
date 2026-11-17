package com.scare.app.presentation.exercise.plank

import com.scare.app.session.HoldSetPoseMeasurement
import java.time.Instant
import java.util.Collections

/** A local goal-completed outcome, captured before analyzer/owner disposal. No server-save claim. */
class PlankSessionOutcome internal constructor(val config: PlankSessionConfig,
    completedSetHoldDurations: List<Long>, val startedAt: Instant, val endedAt: Instant, val durationMs: Long,
    poseMeasurements: List<HoldSetPoseMeasurement> = emptyList()) {
    val poseMeasurements: List<HoldSetPoseMeasurement> = Collections.unmodifiableList(poseMeasurements.toList())
    val completedSetHoldDurations: List<Long> = Collections.unmodifiableList(completedSetHoldDurations.toList())
    val acceptedHoldDurationMs: Long get() = completedSetHoldDurations.sum()
    init {
        require(this.completedSetHoldDurations.size == config.goal.setCount)
        require(this.completedSetHoldDurations.all { it == config.goal.holdDurationMsPerSet })
        require(durationMs >= 0)
    }
}