package com.scare.app.pose

data class PosePoint(
    val landmark: PoseLandmark,
    val x: Float,
    val y: Float,
    val z: Float,
    val visibility: Float?,
    val presence: Float?
)