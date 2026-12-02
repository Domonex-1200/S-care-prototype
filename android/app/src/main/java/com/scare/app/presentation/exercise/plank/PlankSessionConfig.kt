package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.plank.PlankThresholds
import com.scare.app.session.PlankWorkoutGoal

/** Session-local immutable configuration; no preset scaling, persistence, or global mutation. */
data class PlankSessionConfig(val goal: PlankWorkoutGoal, val thresholds: PlankThresholds = PlankThresholds.INITIAL,
    val maxObservationGapMs: Long = DEFAULT_MAX_OBSERVATION_GAP_MS) {
    companion object {
        const val DEFAULT_MAX_OBSERVATION_GAP_MS = 2_000L
        const val CAMERA_MAX_OBSERVATION_GAP_MS = 450L
    }
    init {
        require(maxObservationGapMs in 1..DEFAULT_MAX_OBSERVATION_GAP_MS)
        with(thresholds) {
            require(listOf(elbowMinDeg, elbowMaxDeg, bodyGoodMinDeg, bodyWarningMinDeg,
                kneeGoodMinDeg, kneeWarningMinDeg).all { it.isFinite() && it in 0.0..180.0 })
            require(elbowMinDeg <= elbowMaxDeg)
            require(maxInclinationFromHorizontalDeg == null || maxInclinationFromHorizontalDeg in 0.0..90.0)
            require(shoulderElbowGoodMaxOffset.isFinite() && shoulderElbowWarningMaxOffset.isFinite())
            require(shoulderElbowGoodMaxOffset >= 0 && shoulderElbowGoodMaxOffset <= shoulderElbowWarningMaxOffset)
            require(bodyWarningMinDeg <= bodyGoodMinDeg && kneeWarningMinDeg <= kneeGoodMinDeg)
        }
    }
}
