package com.scare.app.analysis.pushup

import com.scare.app.analysis.common.RepetitionMotionThresholds

data class PushUpThresholds(
    val elbowTopMinDeg: Double,
    val elbowBottomMinDeg: Double,
    val elbowBottomMaxDeg: Double,
    val bodyGoodMinDeg: Double,
    val bodyWarningMinDeg: Double,
    val maxBodyInclinationFromHorizontalDeg: Double = 50.0,
    val motion: RepetitionMotionThresholds? = null,
    val countingMinBodyAlignmentDeg: Double? = null
) {
    companion object {
        val INITIAL = PushUpThresholds(
            elbowTopMinDeg = 160.0,
            elbowBottomMinDeg = 70.0,
            elbowBottomMaxDeg = 110.0,
            bodyGoodMinDeg = 170.0,
            bodyWarningMinDeg = 165.0
        )
        val CAMERA_PILOT = INITIAL.copy(
            elbowTopMinDeg = 150.0,
            countingMinBodyAlignmentDeg = 145.0,
            motion = RepetitionMotionThresholds(
                minimumTravel = 0.08, maximumSupportDrift = 0.10, minimumSecondaryTravel = 0.025
            )
        )
    }
}
