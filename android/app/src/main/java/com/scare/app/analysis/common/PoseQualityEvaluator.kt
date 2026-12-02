package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint

object PoseQualityEvaluator {

    fun evaluate(
        frame: PoseFrame,
        requiredLandmarks: Set<PoseLandmark>,
        thresholds: PoseQualityThresholds
    ): PoseTrackingStatus {

        if (frame.points.isEmpty()) {
            return PoseTrackingStatus.NO_POSE
        }

        return if (requiredLandmarks.any { !usable(frame.points[it], thresholds) }) {
            PoseTrackingStatus.LOW_CONFIDENCE
        } else {
            PoseTrackingStatus.TRACKING
        }
    }

    internal fun usable(point: PosePoint?, thresholds: PoseQualityThresholds): Boolean =
        point != null && point.x in 0f..1f && point.y in 0f..1f &&
            (point.visibility?.let { it.isFinite() && it >= thresholds.minVisibility } ?: true) &&
            (point.presence?.let { it.isFinite() && it >= thresholds.minPresence } ?: true)
}
