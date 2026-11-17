package com.scare.app.analysis.plank

data class PlankThresholds(
    val elbowMinDeg: Double,
    val elbowMaxDeg: Double,
    val shoulderElbowGoodMaxOffset: Double,
    val shoulderElbowWarningMaxOffset: Double,
    val bodyGoodMinDeg: Double,
    val bodyWarningMinDeg: Double,
    val kneeGoodMinDeg: Double,
    val kneeWarningMinDeg: Double
) {
    companion object {
        val INITIAL = PlankThresholds(
            elbowMinDeg = 80.0,
            elbowMaxDeg = 100.0,
            shoulderElbowGoodMaxOffset = 0.10,
            shoulderElbowWarningMaxOffset = 0.15,
            bodyGoodMinDeg = 170.0,
            bodyWarningMinDeg = 165.0,
            kneeGoodMinDeg = 165.0,
            kneeWarningMinDeg = 150.0
        )
    }
}
