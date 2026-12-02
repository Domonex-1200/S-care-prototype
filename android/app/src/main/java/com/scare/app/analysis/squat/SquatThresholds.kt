package com.scare.app.analysis.squat

import com.scare.app.analysis.common.RepetitionMotionThresholds

data class SquatThresholds(
    val kneeTopMinDeg: Double,
    val kneeBottomMinDeg: Double,
    val kneeBottomMaxDeg: Double,
    val hipBottomMinDeg: Double,
    val hipBottomMaxDeg: Double,
    val kneeAsymmetryGoodMaxDeg: Double,
    val kneeAsymmetryWarningMaxDeg: Double,
    val trunkShankGoodMaxDiffDeg: Double,
    val trunkShankWarningMaxDiffDeg: Double,
    val motion: RepetitionMotionThresholds? = null,
    val heelLiftTravelRatio: Double? = null
) {
    companion object {
        val INITIAL = SquatThresholds(
            kneeTopMinDeg = 160.0,
            kneeBottomMinDeg = 65.0,
            kneeBottomMaxDeg = 100.0,
            hipBottomMinDeg = 70.0,
            hipBottomMaxDeg = 110.0,
            kneeAsymmetryGoodMaxDeg = 10.0,
            kneeAsymmetryWarningMaxDeg = 15.0,
            trunkShankGoodMaxDiffDeg = 15.0,
            trunkShankWarningMaxDiffDeg = 25.0
        )
        val CAMERA_PILOT = INITIAL.copy(
            kneeTopMinDeg = 150.0,
            trunkShankGoodMaxDiffDeg = 30.0,
            trunkShankWarningMaxDiffDeg = 45.0,
            heelLiftTravelRatio = 0.035,
            motion = RepetitionMotionThresholds(
                minimumTravel = 0.12, maximumSupportDrift = 0.10, depthToleranceDeg = 12.0
            )
        )
    }
}
