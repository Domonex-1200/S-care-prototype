package com.scare.app.analysis.lunge

data class LungeThresholds(
    val kneeTopMinDeg: Double,
    val frontKneeBottomMaxDeg: Double,
    val frontHipBottomMinDeg: Double,
    val frontHipBottomMaxDeg: Double,
    val trunkGoodMaxInclinationDeg: Double,
    val trunkWarningMaxInclinationDeg: Double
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
    }
}
