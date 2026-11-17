package com.scare.app.analysis.pushup

import com.scare.app.pose.PoseLandmark

object PushUpPoseRequirements {

    val leftSide: Set<PoseLandmark> = setOf(
        PoseLandmark.LEFT_SHOULDER,
        PoseLandmark.LEFT_ELBOW,
        PoseLandmark.LEFT_WRIST,
        PoseLandmark.LEFT_HIP,
        PoseLandmark.LEFT_ANKLE
    )

    val rightSide: Set<PoseLandmark> = setOf(
        PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.RIGHT_ELBOW,
        PoseLandmark.RIGHT_WRIST,
        PoseLandmark.RIGHT_HIP,
        PoseLandmark.RIGHT_ANKLE
    )

    fun forSide(side: PushUpSide): Set<PoseLandmark> = when (side) {
        PushUpSide.LEFT -> leftSide
        PushUpSide.RIGHT -> rightSide
    }
}
