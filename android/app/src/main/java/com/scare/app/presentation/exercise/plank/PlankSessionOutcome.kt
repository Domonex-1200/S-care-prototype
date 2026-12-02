package com.scare.app.presentation.exercise.plank

import com.scare.app.session.HoldSetPoseMeasurement
import com.scare.app.session.WorkoutPhaseTiming
import java.time.Instant
import java.util.Collections

/** Completed sets captured before the camera and session owner are released. */
class PlankSessionOutcome internal constructor(val config: PlankSessionConfig,
    completedSetHoldDurations: List<Long>, val startedAt: Instant, val endedAt: Instant, val durationMs: Long,
    poseMeasurements: List<HoldSetPoseMeasurement> = emptyList(),
    val timing: WorkoutPhaseTiming? = null) {
    val poseMeasurements: List<HoldSetPoseMeasurement> = Collections.unmodifiableList(poseMeasurements.toList())
    val completedSetHoldDurations: List<Long> = Collections.unmodifiableList(completedSetHoldDurations.toList())
    val acceptedHoldDurationMs: Long get() = completedSetHoldDurations.sum()
    val goalCompleted: Boolean get() = completedSetHoldDurations.size == config.goal.setCount
    init {
        require(this.completedSetHoldDurations.size in 1..config.goal.setCount)
        require(this.completedSetHoldDurations.all { it == config.goal.holdDurationMsPerSet })
        require(durationMs >= 0)
    }
}
