package com.scare.app.camera

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseOverlaySmootherTest {
    private val smoother = PoseOverlaySmoother()
    private val knee = PoseLandmark.LEFT_KNEE

    @Test fun `small motion is smoothed without mutating the raw frame`() {
        smoother.update(frame(0, 0.40f))
        val raw = frame(33, 0.42f)
        val drawn = smoother.update(raw).points.getValue(knee).x
        assertTrue(drawn > 0.40f && drawn < 0.42f)
        assertEquals(0.42f, raw.points.getValue(knee).x, 0f)
    }

    @Test fun `one large jump is held and a matching next frame is accepted`() {
        smoother.update(frame(0, 0.30f))
        assertEquals(0.30f, smoother.update(frame(33, 0.70f)).points.getValue(knee).x, 0f)
        assertEquals(0.72f, smoother.update(frame(66, 0.72f)).points.getValue(knee).x, 0f)
    }

    @Test fun `occluded joints are hidden and a long frame gap clears stale positions`() {
        smoother.update(frame(0, 0.30f))
        assertTrue(smoother.update(frame(33, 0.31f, visibility = 0.2f)).points.isEmpty())
        assertEquals(0.80f, smoother.update(frame(66, 0.80f)).points.getValue(knee).x, 0f)
        assertEquals(0.30f, smoother.update(frame(366, 0.30f)).points.getValue(knee).x, 0f)
    }

    private fun frame(timestampMs: Long, x: Float, visibility: Float = 0.9f) =
        PoseFrame(timestampMs, mapOf(knee to PosePoint(knee, x, 0.50f, 0f, visibility, 0.9f)), 640, 480)
}
