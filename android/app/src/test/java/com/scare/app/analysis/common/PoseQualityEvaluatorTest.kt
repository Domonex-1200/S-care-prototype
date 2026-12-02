package com.scare.app.analysis.common

import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseLandmark
import org.junit.Assert.assertEquals
import org.junit.Test

class PoseQualityEvaluatorTest {

    private val thresholds = PoseQualityThresholds(
        minVisibility = 0.7f,
        minPresence = 0.7f
    )

    private val requiredLandmarks = setOf(
        PoseLandmark.LEFT_HIP,
        PoseLandmark.LEFT_KNEE,
        PoseLandmark.LEFT_ANKLE
    )

    @Test
    fun `empty pose returns no pose`() {
        val frame = PoseFrameFixture.frame(
            timestampMs = 1000L,
            points = emptyMap(),
            sourceWidth = 640,
            sourceHeight = 480
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.NO_POSE, result)
    }

    @Test
    fun `missing required landmark returns low confidence`() {
        val hip = point(
            PoseLandmark.LEFT_HIP,
            visibility = 0.9f,
            presence = 0.9f
        )

        val knee = point(
            PoseLandmark.LEFT_KNEE,
            visibility = 0.9f,
            presence = 0.9f
        )

        val frame = PoseFrameFixture.frame(
            timestampMs = 1000L,
            points = mapOf(
                PoseLandmark.LEFT_HIP to hip,
                PoseLandmark.LEFT_KNEE to knee
            ),
            sourceWidth = 640,
            sourceHeight = 480
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, result)
    }

    @Test
    fun `visibility below threshold returns low confidence`() {
        val frame = completeFrame(
            kneeVisibility = 0.69f
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, result)
    }

    @Test
    fun `presence below threshold returns low confidence`() {
        val frame = completeFrame(
            kneePresence = 0.69f
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, result)
    }

    @Test
    fun `null confidence values are skipped`() {
        val frame = completeFrame(
            kneeVisibility = null,
            kneePresence = null
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.TRACKING, result)
    }

    @Test
    fun `confidence equal to threshold is tracking`() {
        val frame = completeFrame(
            kneeVisibility = 0.7f,
            kneePresence = 0.7f
        )

        val result = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = requiredLandmarks,
            thresholds = thresholds
        )

        assertEquals(PoseTrackingStatus.TRACKING, result)
    }

    @Test
    fun `required joint outside the captured image is not measurable even with high confidence`() {
        val complete = completeFrame()
        val ankle = complete.points.getValue(PoseLandmark.LEFT_ANKLE)
        for (x in listOf(-0.02f, 1.02f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val frame = complete.copy(points = complete.points + (ankle.landmark to ankle.copy(x = x)))
            assertEquals(PoseTrackingStatus.LOW_CONFIDENCE,
                PoseQualityEvaluator.evaluate(frame, requiredLandmarks, thresholds))
        }
    }

    @Test
    fun `invalid confidence is different from absent confidence`() {
        val frame = completeFrame(kneeVisibility = Float.NaN)
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE,
            PoseQualityEvaluator.evaluate(frame, requiredLandmarks, thresholds))
    }

    private fun completeFrame(
        kneeVisibility: Float? = 0.9f,
        kneePresence: Float? = 0.9f
    ) = PoseFrameFixture.frame(
        timestampMs = 1000L,
        points = listOf(
            point(
                PoseLandmark.LEFT_HIP,
                visibility = 0.9f,
                presence = 0.9f
            ),
            point(
                PoseLandmark.LEFT_KNEE,
                visibility = kneeVisibility,
                presence = kneePresence
            ),
            point(
                PoseLandmark.LEFT_ANKLE,
                visibility = 0.9f,
                presence = 0.9f
            )
        ).associateBy { it.landmark },
        sourceWidth = 640,
        sourceHeight = 480
    )

    private fun point(
        landmark: PoseLandmark,
        visibility: Float?,
        presence: Float?
    ) = PoseFrameFixture.point(
        landmark = landmark,
        x = 0.5f,
        y = 0.5f,
        z = 0f,
        visibility = visibility,
        presence = presence
    )
}
