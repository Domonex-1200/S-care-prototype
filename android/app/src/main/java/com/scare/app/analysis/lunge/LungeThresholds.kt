package com.scare.app.analysis.lunge

import com.scare.app.analysis.common.RepetitionMotionThresholds

data class LungeThresholds(
    val kneeTopMinDeg: Double,
    val frontKneeBottomMaxDeg: Double,
    val frontHipBottomMinDeg: Double,
    val frontHipBottomMaxDeg: Double,
    val trunkGoodMaxInclinationDeg: Double,
    val trunkWarningMaxInclinationDeg: Double,
    val splitRearTopMinDeg: Double? = null,
    val minimumSplitFootSeparation: Double = 0.22,
    val motion: RepetitionMotionThresholds? = null,
    val countingDepthToleranceDeg: Double = 0.0
) {
    companion object {
        val INITIAL = LungeThresholds(
            kneeTopMinDeg = 160.0,
            frontKneeBottomMaxDeg = 100.0,
            frontHipBottomMinDeg = 70.0,
            frontHipBottomMaxDeg = 110.0,
            trunkGoodMaxInclinationDeg = 10.0,
            trunkWarningMaxInclinationDeg = 20.0
        )

        val CAMERA_PILOT = INITIAL.copy(
            kneeTopMinDeg = 150.0,
            frontKneeBottomMaxDeg = 112.0,
            countingDepthToleranceDeg = 4.0,
            trunkGoodMaxInclinationDeg = 27.0,
            trunkWarningMaxInclinationDeg = 40.0,
            splitRearTopMinDeg = 125.0,
            minimumSplitFootSeparation = 0.16,
            motion = RepetitionMotionThresholds(
                minimumTravel = 0.10,
                maximumSupportDrift = 0.12,
                depthToleranceDeg = 0.0
            )
        )
    }
}
