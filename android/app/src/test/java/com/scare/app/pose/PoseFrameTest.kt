package com.scare.app.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseFrameTest {

    @Test
    fun `pose frame keeps timestamp source size and points`() {
        val leftShoulder = PosePoint(
            landmark = PoseLandmark.LEFT_SHOULDER,
            x = 0.25f,
            y = 0.30f,
            z = -0.10f,
            visibility = 0.95f,
            presence = 0.98f
        )

        val frame = PoseFrame(
            timestampMs = 1234L,
            points = mapOf(
                PoseLandmark.LEFT_SHOULDER to leftShoulder
            ),
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertEquals(1234L, frame.timestampMs)
        assertEquals(480, frame.sourceWidth)
        assertEquals(640, frame.sourceHeight)

        assertEquals(
            leftShoulder,
            frame.points[PoseLandmark.LEFT_SHOULDER]
        )
    }

    @Test
    fun `pose frame can represent no detected pose`() {
        val frame = PoseFrame(
            timestampMs = 2000L,
            points = emptyMap(),
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertTrue(frame.points.isEmpty())
        assertEquals(2000L, frame.timestampMs)
        assertEquals(480, frame.sourceWidth)
        assertEquals(640, frame.sourceHeight)
    }
}