package com.scare.app.analysis.squat

import com.scare.app.pose.PoseLandmark

object SquatPoseRequirements {

    val leftSide: Set<PoseLandmark> =
        setOf(
            PoseLandmark.LEFT_SHOULDER,
            PoseLandmark.LEFT_HIP,
            PoseLandmark.LEFT_KNEE,
            PoseLandmark.LEFT_ANKLE
        )

    val rightSide: Set<PoseLandmark> =
        setOf(
            PoseLandmark.RIGHT_SHOULDER,
            PoseLandmark.RIGHT_HIP,
            PoseLandmark.RIGHT_KNEE,
            PoseLandmark.RIGHT_ANKLE
        )

    internal val frontMovement = (leftSide + rightSide) - setOf(PoseLandmark.LEFT_KNEE, PoseLandmark.RIGHT_KNEE)

    fun forSide(
        side: SquatSide
    ): Set<PoseLandmark> =
        when (side) {
            SquatSide.LEFT ->
                leftSide

            SquatSide.RIGHT ->
                rightSide
        }
}
