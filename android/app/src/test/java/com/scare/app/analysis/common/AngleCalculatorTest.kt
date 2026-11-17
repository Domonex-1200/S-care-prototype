package com.scare.app.analysis.common

import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleCalculatorTest {

    @Test
    fun `calculateAngle returns 90 degrees for right angle`() {
        val first = point(
            landmark = PoseLandmark.LEFT_HIP,
            x = 0f,
            y = 0.5f
        )

        val vertex = point(
            landmark = PoseLandmark.LEFT_KNEE,
            x = 0f,
            y = 0f
        )

        val third = point(
            landmark = PoseLandmark.LEFT_ANKLE,
            x = 0.5f,
            y = 0f
        )

        val result = AngleCalculator.calculateAngle(
            first = first,
            vertex = vertex,
            third = third,
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertEquals(90.0, result, 0.0001)
    }

    @Test
    fun `calculateAngle returns 180 degrees for straight line`() {
        val first = point(
            landmark = PoseLandmark.LEFT_HIP,
            x = 0.25f,
            y = 0.5f
        )

        val vertex = point(
            landmark = PoseLandmark.LEFT_KNEE,
            x = 0.5f,
            y = 0.5f
        )

        val third = point(
            landmark = PoseLandmark.LEFT_ANKLE,
            x = 0.75f,
            y = 0.5f
        )

        val result = AngleCalculator.calculateAngle(
            first = first,
            vertex = vertex,
            third = third,
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertEquals(180.0, result, 0.0001)
    }

    @Test
    fun `calculateAngle returns NaN when vector length is zero`() {
        val first = point(
            landmark = PoseLandmark.LEFT_HIP,
            x = 0.5f,
            y = 0.5f
        )

        val vertex = point(
            landmark = PoseLandmark.LEFT_KNEE,
            x = 0.5f,
            y = 0.5f
        )

        val third = point(
            landmark = PoseLandmark.LEFT_ANKLE,
            x = 0.75f,
            y = 0.5f
        )

        val result = AngleCalculator.calculateAngle(
            first = first,
            vertex = vertex,
            third = third,
            sourceWidth = 480,
            sourceHeight = 640
        )

        assertTrue(result.isNaN())
    }

    private fun point(
        landmark: PoseLandmark,
        x: Float,
        y: Float
    ) = PosePoint(
        landmark = landmark,
        x = x,
        y = y,
        z = 0f,
        visibility = 1f,
        presence = 1f
    )

    @Test
    fun `calculateAngle accounts for source aspect ratio`() {
        val first = point(
            landmark = PoseLandmark.LEFT_HIP,
            x = 0f,
            y = 0.375f
        )

        val vertex = point(
            landmark = PoseLandmark.LEFT_KNEE,
            x = 0.5f,
            y = 0.375f
        )

        val third = point(
            landmark = PoseLandmark.LEFT_ANKLE,
            x = 0.5f,
            y = 0.75f
        )

        val result = AngleCalculator.calculateAngle(
            first = first,
            vertex = vertex,
            third = third,
            sourceWidth = 640,
            sourceHeight = 480
        )

        assertEquals(90.0, result, 0.0001)
    }
}