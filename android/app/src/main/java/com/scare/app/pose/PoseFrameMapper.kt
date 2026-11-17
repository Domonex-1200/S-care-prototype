package com.scare.app.pose

import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

object PoseFrameMapper {

    fun map(
        result: PoseLandmarkerResult,
        sourceWidth: Int,
        sourceHeight: Int
    ): PoseFrame {

        val landmarks = result.landmarks()
            .firstOrNull()
            .orEmpty()

        val points = mutableMapOf<PoseLandmark, PosePoint>()

        landmarks.forEachIndexed { index, landmark ->

            val poseLandmark =
                PoseLandmark.fromMediaPipeIndex(index)
                    ?: return@forEachIndexed

            points[poseLandmark] = PosePoint(
                landmark = poseLandmark,
                x = landmark.x(),
                y = landmark.y(),
                z = landmark.z(),
                visibility = landmark.visibility().orElse(null),
                presence = landmark.presence().orElse(null)
            )
        }

        return PoseFrame(
            timestampMs = result.timestampMs(),
            points = points,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight
        )
    }
}