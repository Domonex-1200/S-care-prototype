package com.scare.app.analysis.pushup

data class PushUpThresholds(
    val elbowTopMinDeg: Double,
    val elbowBottomMinDeg: Double,
    val elbowBottomMaxDeg: Double,
    val bodyGoodMinDeg: Double,
    val bodyWarningMinDeg: Double
) {
    companion object {
        val INITIAL = PushUpThresholds(
            elbowTopMinDeg = 160.0,
            elbowBottomMinDeg = 70.0,
            elbowBottomMaxDeg = 110.0,
            bodyGoodMinDeg = 170.0,
            bodyWarningMinDeg = 165.0
        )
    }
}
