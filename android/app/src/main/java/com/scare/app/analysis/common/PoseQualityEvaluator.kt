package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark

object PoseQualityEvaluator {

    fun evaluate(
        frame: PoseFrame,
        requiredLandmarks: Set<PoseLandmark>,
        thresholds: PoseQualityThresholds
    ): PoseTrackingStatus {

        if (frame.points.isEmpty()) {
            return PoseTrackingStatus.NO_POSE
        }

        val requiredPoints = requiredLandmarks.map { landmark ->
            frame.points[landmark]
                ?: return PoseTrackingStatus.LOW_CONFIDENCE
        }

        val hasLowConfidencePoint = requiredPoints.any { point ->
            val visibilityTooLow =
                point.visibility?.let {
                    it < thresholds.minVisibility
                } ?: false

            val presenceTooLow =
                point.presence?.let {
                    it < thresholds.minPresence
                } ?: false

            visibilityTooLow || presenceTooLow
        }

        return if (hasLowConfidencePoint) {
            PoseTrackingStatus.LOW_CONFIDENCE
        } else {
            PoseTrackingStatus.TRACKING
        }
    }
}