package com.scare.app.fixture

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint

object PoseFrameFixture {

    fun point(
        landmark: PoseLandmark,
        x: Float,
        y: Float,
        z: Float,
        visibility: Float?,
        presence: Float?
    ): PosePoint {
        return PosePoint(
            landmark = landmark,
            x = x,
            y = y,
            z = z,
            visibility = visibility,
            presence = presence
        )
    }

    fun frame(
        timestampMs: Long,
        points: Map<PoseLandmark, PosePoint>,
        sourceWidth: Int,
        sourceHeight: Int
    ): PoseFrame {
        return PoseFrame(
            timestampMs = timestampMs,
            points = points,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight
        )
    }
}