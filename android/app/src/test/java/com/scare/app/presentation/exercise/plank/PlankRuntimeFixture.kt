package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import com.scare.app.session.SessionClock
import java.time.Instant

internal val plankQuality = PoseQualityThresholds(0.5f, 0.5f)

internal class PlankTestClock : SessionClock {
    var now = 0L
    var utc = Instant.EPOCH
    override fun monotonicNowMs() = now
    override fun utcNow() = utc
}

/** Side-view geometry: 90-degree elbow and straight body/knee by default. */
internal fun plankFrame(timestamp: Long, warning: Boolean = false, error: Boolean = false,
    confidence: Float = 0.9f): PoseFrame {
    val ankleY = if (warning) 0.46f else 0.4f
    val coordinates = listOf(
        Triple(PoseLandmark.LEFT_SHOULDER, 0.3f, 0.4f),
        Triple(PoseLandmark.LEFT_ELBOW, 0.3f, 0.5f),
        Triple(PoseLandmark.LEFT_WRIST, if (error) 0.3f else 0.4f, if (error) 0.6f else 0.5f),
        Triple(PoseLandmark.LEFT_HIP, 0.5f, 0.4f),
        Triple(PoseLandmark.LEFT_KNEE, 0.65f, (0.4f + ankleY) / 2),
        Triple(PoseLandmark.LEFT_ANKLE, 0.8f, ankleY)
    )
    return PoseFrame(timestamp, coordinates.associate { (landmark, x, y) ->
        landmark to PosePoint(landmark, x, y, 0f, confidence, confidence)
    }, 1000, 1000)
}
