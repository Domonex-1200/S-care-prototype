package com.scare.app.analysis.plank

import com.scare.app.pose.PoseLandmark

object PlankPoseRequirements {

    val leftSide: Set<PoseLandmark> = setOf(
        PoseLandmark.LEFT_SHOULDER,
        PoseLandmark.LEFT_ELBOW,
        PoseLandmark.LEFT_WRIST,
        PoseLandmark.LEFT_HIP,
        PoseLandmark.LEFT_KNEE,
        PoseLandmark.LEFT_ANKLE
    )

    val rightSide: Set<PoseLandmark> = setOf(
        PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.RIGHT_ELBOW,
        PoseLandmark.RIGHT_WRIST,
        PoseLandmark.RIGHT_HIP,
        PoseLandmark.RIGHT_KNEE,
        PoseLandmark.RIGHT_ANKLE
    )

    fun forSide(side: PlankSide): Set<PoseLandmark> = when (side) {
        PlankSide.LEFT -> leftSide
        PlankSide.RIGHT -> rightSide
    }
}
