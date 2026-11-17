package com.scare.app.fixture

import com.scare.app.pose.PoseLandmark
import org.junit.Assert.assertEquals
import org.junit.Test

class PoseFrameFixtureTest {

    @Test
    fun `frame creates pose frame with explicit fixture values`() {
        val leftKnee = PoseFrameFixture.point(
            landmark = PoseLandmark.LEFT_KNEE,
            x = 0.4f,
            y = 0.6f,
            z = -0.1f,
            visibility = 0.95f,
            presence = 0.98f
        )

        val frame = PoseFrameFixture.frame(
            timestampMs = 1000L,
            points = mapOf(
                PoseLandmark.LEFT_KNEE to leftKnee
            ),
            sourceWidth = 640,
            sourceHeight = 480
        )

        assertEquals(1000L, frame.timestampMs)
        assertEquals(640, frame.sourceWidth)
        assertEquals(480, frame.sourceHeight)
        assertEquals(
            leftKnee,
            frame.points[PoseLandmark.LEFT_KNEE]
        )
    }
}