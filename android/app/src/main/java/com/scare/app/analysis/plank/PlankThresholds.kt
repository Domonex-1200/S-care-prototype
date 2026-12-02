package com.scare.app.analysis.plank

data class PlankThresholds(
    val elbowMinDeg: Double,
    val elbowMaxDeg: Double,
    val shoulderElbowGoodMaxOffset: Double,
    val shoulderElbowWarningMaxOffset: Double,
    val bodyGoodMinDeg: Double,
    val bodyWarningMinDeg: Double,
    val kneeGoodMinDeg: Double,
    val kneeWarningMinDeg: Double,
    val maxInclinationFromHorizontalDeg: Double? = null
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

        // Camera perspective and joint placement can move the projected elbow away from 90°.
        val CAMERA_PILOT = INITIAL.copy(elbowMinDeg = 60.0, elbowMaxDeg = 125.0,
            shoulderElbowWarningMaxOffset = 0.30, bodyWarningMinDeg = 150.0, kneeWarningMinDeg = 145.0,
            maxInclinationFromHorizontalDeg = 35.0)
    }
}
