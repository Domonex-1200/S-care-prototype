package com.scare.app.pose

data class PoseFrame(
    val timestampMs: Long,
    val points: Map<PoseLandmark, PosePoint>,
    val sourceWidth: Int,
    val sourceHeight: Int
)