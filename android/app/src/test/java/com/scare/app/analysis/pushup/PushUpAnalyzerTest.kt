package com.scare.app.analysis.pushup

import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushUpAnalyzerTest {
    @Test
    fun `fast valid pushup counts immediately and a hip hinge does not count`() {
        val analyzer = analyzer()
        analyzer.analyze(frame(1_000, 170.0))
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_130, 95.0)).phase)
        assertEquals(1, analyzer.analyze(frame(1_260, 170.0)).repetitionCount)
        analyzer.analyze(frame(1_390, 170.0, bodyAngle = 150.0))
        assertEquals(1, analyzer.analyze(frame(1_520, 170.0)).repetitionCount)
        analyzer.analyze(frame(1_650, 95.0, bodyAngle = 150.0))
        val invalid = analyzer.analyze(frame(1_780, 170.0))
        assertEquals(1, invalid.repetitionCount)
        assertEquals(PushUpFeedbackCode.BODY_MISALIGNMENT, invalid.feedback.single().code)
    }

    @Test
    fun `initial top prepares repetition tracking`() {
        val result = analyzer().analyze(frame(1_000L, 170.0))

        assertEquals(PoseTrackingStatus.TRACKING, result.trackingStatus)
        assertEquals(PushUpPhase.TOP, result.phase)
        assertEquals(0, result.repetitionCount)
        assertNull(result.holdDurationMs)
    }

    @Test
    fun `normal repetition increments once at top`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        assertEquals(PushUpPhase.DESCENDING, analyzer.analyze(frame(1_100L, 140.0)).phase)
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_200L, 110.0)).phase)
        assertEquals(PushUpPhase.ASCENDING, analyzer.analyze(frame(1_300L, 130.0)).phase)

        val result = analyzer.analyze(frame(1_400L, 160.0))

        assertEquals(PushUpPhase.TOP, result.phase)
        assertEquals(1, result.repetitionCount)
    }

    @Test
    fun `two repetitions increment twice`() {
        val analyzer = analyzer()

        completeRepetition(analyzer, 1_000L)
        completeRepetition(analyzer, 2_000L)

        assertEquals(2, analyzer.analyze(frame(2_500L, 170.0)).repetitionCount)
    }

    @Test
    fun `starting at bottom does not count until top has prepared tracking`() {
        val analyzer = analyzer()

        val bottomStart = analyzer.analyze(frame(1_000L, 90.0))
        assertNull(bottomStart.phase)
        assertEquals(0, bottomStart.repetitionCount)

        assertEquals(PushUpPhase.TOP, analyzer.analyze(frame(1_100L, 170.0)).phase)
        assertEquals(0, analyzer.analyze(frame(1_200L, 170.0)).repetitionCount)
    }

    @Test
    fun `shallow repetition does not count and emits insufficient depth feedback`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 130.0))
        val shallow = analyzer.analyze(frame(1_200L, 160.0))

        assertEquals(PushUpPhase.TOP, shallow.phase)
        assertEquals(0, shallow.repetitionCount)
        assertEquals(PushUpFeedbackCode.INSUFFICIENT_DEPTH, shallow.feedback.single().code)
        assertEquals(FeedbackSeverity.WARNING, shallow.feedback.single().severity)
        assertEquals(BodyPart.ELBOW, shallow.feedback.single().target)
        assertTrue(analyzer.analyze(frame(1_300L, 170.0)).feedback.isEmpty())
    }

    @Test
    fun `deep pushup below 70 degrees is a valid bottom and counts`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_200L, 65.0)).phase)
        analyzer.analyze(frame(1_300L, 130.0))

        assertEquals(1, analyzer.analyze(frame(1_400L, 170.0)).repetitionCount)
    }

    @Test
    fun `160 and 110 degree boundaries follow policy`() {
        val analyzer = analyzer()

        assertEquals(PushUpPhase.TOP, analyzer.analyze(frame(1_000L, 160.0)).phase)
        assertEquals(PushUpPhase.DESCENDING, analyzer.analyze(frame(1_100L, 159.9)).phase)
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_200L, 110.0)).phase)
        assertEquals(PushUpPhase.ASCENDING, analyzer.analyze(frame(1_300L, 110.1)).phase)
        assertEquals(1, analyzer.analyze(frame(1_400L, 160.0)).repetitionCount)
    }

    @Test
    fun `70 degree reference boundary does not invalidate bottom`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))

        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_200L, 70.0)).phase)
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_300L, 69.9)).phase)
    }

    @Test
    fun `bottom and top hold frames do not duplicate count`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))
        analyzer.analyze(frame(1_200L, 90.0))
        assertEquals(0, analyzer.analyze(frame(1_300L, 90.0)).repetitionCount)
        analyzer.analyze(frame(1_400L, 130.0))
        assertEquals(1, analyzer.analyze(frame(1_500L, 170.0)).repetitionCount)
        assertEquals(1, analyzer.analyze(frame(1_600L, 170.0)).repetitionCount)
    }

    @Test
    fun `bottom ascending bottom wobble does not count`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))
        analyzer.analyze(frame(1_200L, 90.0))
        assertEquals(PushUpPhase.ASCENDING, analyzer.analyze(frame(1_300L, 130.0)).phase)
        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_400L, 90.0)).phase)
        assertEquals(0, analyzer.analyze(frame(1_500L, 130.0)).repetitionCount)
    }

    @Test
    fun `left side is selected when only left tracks`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0, leftConfidence = 0.9f, rightConfidence = 0.1f))
        val result = analyzer.analyze(frame(1_100L, 140.0, leftConfidence = 0.9f, rightConfidence = 0.1f))

        assertEquals(PushUpPhase.DESCENDING, result.phase)
    }

    @Test
    fun `right side is selected when only right tracks`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0, leftConfidence = 0.1f, rightConfidence = 0.9f))
        val result = analyzer.analyze(frame(1_100L, 140.0, leftConfidence = 0.1f, rightConfidence = 0.9f))

        assertEquals(PushUpPhase.DESCENDING, result.phase)
    }

    @Test
    fun `higher confidence side is selected and equal confidence selects left`() {
        val higherRight = analyzer()
        higherRight.analyze(frame(1_000L, 170.0, leftConfidence = 0.7f, rightConfidence = 0.9f))
        val rightDrivesPhase = higherRight.analyze(
            frame(1_100L, leftElbowAngle = 170.0, rightElbowAngle = 140.0, leftConfidence = 0.7f, rightConfidence = 0.9f)
        )
        assertEquals(PushUpPhase.DESCENDING, rightDrivesPhase.phase)

        val tie = analyzer()
        tie.analyze(frame(2_000L, 170.0, leftConfidence = 0.9f, rightConfidence = 0.9f))
        val leftDrivesPhase = tie.analyze(
            frame(2_100L, leftElbowAngle = 140.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.9f)
        )
        assertEquals(PushUpPhase.DESCENDING, leftDrivesPhase.phase)
    }

    @Test
    fun `selected side does not switch and low confidence recovery preserves progress`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.analyze(frame(1_100L, leftElbowAngle = 140.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.7f))

        val lost = analyzer.analyze(frame(1_200L, leftElbowAngle = 90.0, rightElbowAngle = 170.0, leftConfidence = 0.1f, rightConfidence = 0.99f))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, lost.trackingStatus)
        assertNull(lost.phase)

        val recovered = analyzer.analyze(frame(1_300L, leftElbowAngle = 90.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.99f))
        assertEquals(PushUpPhase.BOTTOM, recovered.phase)
        analyzer.analyze(frame(1_400L, leftElbowAngle = 130.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.99f))
        assertEquals(1, analyzer.analyze(frame(1_500L, leftElbowAngle = 170.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.99f)).repetitionCount)
    }

    @Test
    fun `no pose missing landmarks and null confidence preserve state`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))

        val noPose = analyzer.analyze(PoseFrameFixture.frame(1_200L, emptyMap(), 1_000, 1_000))
        assertEquals(PoseTrackingStatus.NO_POSE, noPose.trackingStatus)
        assertEquals(0, noPose.repetitionCount)

        val missing = analyzer.analyze(frame(1_300L, 90.0).copy(points = frame(1_300L, 90.0).points - PoseLandmark.LEFT_WRIST))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, missing.trackingStatus)

        val source = frame(1_400L, 90.0)
        val visibilityNull = source.copy(
            points = source.points + (
                PoseLandmark.LEFT_WRIST to source.points.getValue(PoseLandmark.LEFT_WRIST)
                    .copy(visibility = null)
                )
        )
        assertEquals(PoseTrackingStatus.TRACKING, analyzer.analyze(visibilityNull).trackingStatus)

        val presenceNull = source.copy(
            points = source.points + (
                PoseLandmark.LEFT_WRIST to source.points.getValue(PoseLandmark.LEFT_WRIST)
                    .copy(presence = null)
                )
        )
        val recovered = analyzer.analyze(presenceNull)
        assertEquals(PoseTrackingStatus.TRACKING, recovered.trackingStatus)
        assertEquals(PushUpPhase.BOTTOM, recovered.phase)
    }

    @Test
    fun `body feedback follows 170 and 165 degree policy and is frame local`() {
        assertTrue(bottomResult(170.0).feedback.isEmpty())

        val warningAt165 = bottomResult(165.0).feedback.single()
        assertEquals(PushUpFeedbackCode.BODY_MISALIGNMENT, warningAt165.code)
        assertEquals(FeedbackSeverity.WARNING, warningAt165.severity)
        assertEquals(BodyPart.HIP, warningAt165.target)

        assertEquals(FeedbackSeverity.WARNING, bottomResult(166.0).feedback.single().severity)
        assertEquals(FeedbackSeverity.ERROR, bottomResult(164.0).feedback.single().severity)

        val analyzer = analyzer()
        analyzer.analyze(frame(1_000L, 170.0, bodyAngle = 160.0))
        analyzer.analyze(frame(1_100L, 140.0, bodyAngle = 160.0))
        val misaligned = analyzer.analyze(frame(1_200L, 90.0, bodyAngle = 160.0))
        assertEquals(PushUpFeedbackCode.BODY_MISALIGNMENT, misaligned.feedback.single().code)
        assertTrue(analyzer.analyze(frame(1_300L, 90.0, bodyAngle = 175.0)).feedback.isEmpty())
    }

    @Test
    fun `degenerate nan and infinity geometry return low confidence without state mutation`() {
        val analyzer = analyzer()
        analyzer.analyze(frame(1_000L, 170.0))
        analyzer.analyze(frame(1_100L, 140.0))

        val source = frame(1_200L, 90.0)
        val degenerate = source.copy(points = source.points + (PoseLandmark.LEFT_WRIST to source.points.getValue(PoseLandmark.LEFT_ELBOW).copy(landmark = PoseLandmark.LEFT_WRIST)))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(degenerate).trackingStatus)

        val nan = source.copy(points = source.points + (PoseLandmark.LEFT_HIP to source.points.getValue(PoseLandmark.LEFT_HIP).copy(x = Float.NaN)))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(nan).trackingStatus)

        val infinity = source.copy(points = source.points + (PoseLandmark.LEFT_ANKLE to source.points.getValue(PoseLandmark.LEFT_ANKLE).copy(y = Float.POSITIVE_INFINITY)))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(infinity).trackingStatus)

        assertEquals(PushUpPhase.BOTTOM, analyzer.analyze(frame(1_300L, 90.0)).phase)
    }

    @Test
    fun `reset clears phase count readiness and side lock`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, 170.0, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.analyze(frame(1_100L, leftElbowAngle = 140.0, rightElbowAngle = 170.0, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.reset()

        val bottomStart = analyzer.analyze(frame(1_200L, 90.0, leftConfidence = 0.1f, rightConfidence = 0.9f))
        assertNull(bottomStart.phase)
        assertEquals(0, bottomStart.repetitionCount)
        assertEquals(PushUpPhase.TOP, analyzer.analyze(frame(1_300L, 170.0, leftConfidence = 0.1f, rightConfidence = 0.9f)).phase)
    }

    private fun bottomResult(bodyAngle: Double) = analyzer().let { analyzer ->
        analyzer.analyze(frame(1_000L, 170.0, bodyAngle = bodyAngle))
        analyzer.analyze(frame(1_100L, 140.0, bodyAngle = bodyAngle))
        analyzer.analyze(frame(1_200L, 90.0, bodyAngle = bodyAngle))
    }

    private fun completeRepetition(analyzer: PushUpAnalyzer, startTimestampMs: Long) {
        analyzer.analyze(frame(startTimestampMs, 170.0))
        analyzer.analyze(frame(startTimestampMs + 100L, 140.0))
        analyzer.analyze(frame(startTimestampMs + 200L, 90.0))
        analyzer.analyze(frame(startTimestampMs + 300L, 130.0))
        analyzer.analyze(frame(startTimestampMs + 400L, 170.0))
    }

    private fun frame(
        timestampMs: Long,
        elbowAngle: Double = 170.0,
        bodyAngle: Double = 175.0,
        leftElbowAngle: Double = elbowAngle,
        rightElbowAngle: Double = elbowAngle,
        leftConfidence: Float? = 0.9f,
        rightConfidence: Float? = 0.9f
    ): PoseFrame {
        val points = sidePoints(PushUpSide.LEFT, leftElbowAngle, bodyAngle, leftConfidence) +
                sidePoints(PushUpSide.RIGHT, rightElbowAngle, bodyAngle, rightConfidence)
        return PoseFrameFixture.frame(timestampMs, points.associateBy { it.landmark }, 1_000, 1_000)
    }

    private fun sidePoints(
        side: PushUpSide,
        elbowAngle: Double,
        bodyAngle: Double,
        confidence: Float?
    ): List<PosePoint> {
        val hipX = if (side == PushUpSide.LEFT) 0.50 else 0.55
        val hipY = 0.50
        val shoulderX = hipX - 0.10
        val shoulderY = 0.40
        val bodyVectorX = shoulderX - hipX
        val bodyVectorY = shoulderY - hipY
        val bodyLength = 0.20
        val bodyRadians = Math.toRadians(bodyAngle)
        val bodyMagnitude = kotlin.math.sqrt(bodyVectorX * bodyVectorX + bodyVectorY * bodyVectorY)
        val unitBodyX = bodyVectorX / bodyMagnitude
        val unitBodyY = bodyVectorY / bodyMagnitude
        val ankleX = hipX + (bodyLength * (cos(bodyRadians) * unitBodyX - sin(bodyRadians) * unitBodyY))
        val ankleY = hipY + (bodyLength * (sin(bodyRadians) * unitBodyX + cos(bodyRadians) * unitBodyY))

        val elbowX = shoulderX + 0.10
        val elbowY = shoulderY
        val elbowRadians = Math.toRadians(elbowAngle)
        val wristX = elbowX + 0.10 * cos(Math.PI - elbowRadians)
        val wristY = elbowY - 0.10 * sin(Math.PI - elbowRadians)

        val landmarks = when (side) {
            PushUpSide.LEFT -> listOf(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_ANKLE)
            PushUpSide.RIGHT -> listOf(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_ANKLE)
        }

        return listOf(
            point(landmarks[0], shoulderX, shoulderY, confidence),
            point(landmarks[1], elbowX, elbowY, confidence),
            point(landmarks[2], wristX, wristY, confidence),
            point(landmarks[3], hipX, hipY, confidence),
            point(landmarks[4], ankleX, ankleY, confidence)
        )
    }

    private fun point(landmark: PoseLandmark, x: Double, y: Double, confidence: Float?) =
        PoseFrameFixture.point(landmark, x.toFloat(), y.toFloat(), 0f, confidence, confidence)

    private fun analyzer() = PushUpAnalyzer(
        poseQualityThresholds = PoseQualityThresholds(minVisibility = 0.5f, minPresence = 0.5f)
    )
}
