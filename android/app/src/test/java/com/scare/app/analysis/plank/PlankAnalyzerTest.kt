package com.scare.app.analysis.plank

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
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlankAnalyzerTest {

    @Test
    fun `first valid frame starts holding at zero and later frames accumulate`() {
        val analyzer = analyzer()

        val first = analyzer.analyze(frame(1_000L))
        assertEquals(PlankPhase.HOLDING, first.phase)
        assertNull(first.repetitionCount)
        assertEquals(0L, first.holdDurationMs)

        assertEquals(1_000L, analyzer.analyze(frame(2_000L)).holdDurationMs)
        assertEquals(2_500L, analyzer.analyze(frame(3_500L)).holdDurationMs)
    }

    @Test
    fun `pause recovery excludes tracking gap`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L))
        analyzer.analyze(frame(2_000L))
        val lost = analyzer.analyze(emptyFrame(5_000L))
        assertEquals(PoseTrackingStatus.NO_POSE, lost.trackingStatus)
        assertEquals(1_000L, lost.holdDurationMs)

        assertEquals(1_000L, analyzer.analyze(frame(6_000L)).holdDurationMs)
        assertEquals(2_000L, analyzer.analyze(frame(7_000L)).holdDurationMs)
    }

    @Test
    fun `equal and regressing timestamps do not add or move anchor`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L))
        analyzer.analyze(frame(2_000L))
        assertEquals(1_000L, analyzer.analyze(frame(2_000L)).holdDurationMs)
        assertEquals(1_000L, analyzer.analyze(frame(1_500L)).holdDurationMs)
        assertEquals(2_000L, analyzer.analyze(frame(3_000L)).holdDurationMs)
    }

    @Test
    fun `elbow 80 and 100 are good while values outside range pause hold`() {
        assertTrue(analyzer().analyze(frame(1_000L, elbowAngle = 80.0)).feedback.isEmpty())
        assertTrue(analyzer().analyze(frame(1_000L, elbowAngle = 100.0)).feedback.isEmpty())

        val analyzer = analyzer()
        analyzer.analyze(frame(1_000L))
        analyzer.analyze(frame(2_000L))
        val error = analyzer.analyze(frame(3_000L, elbowAngle = 79.9))
        assertEquals(PlankPhase.READY, error.phase)
        assertEquals(1_000L, error.holdDurationMs)
        assertFeedback(error, PlankFeedbackCode.ELBOW_ANGLE, FeedbackSeverity.ERROR, BodyPart.ELBOW)
        assertFeedback(analyzer.analyze(frame(4_000L, elbowAngle = 100.1)), PlankFeedbackCode.ELBOW_ANGLE, FeedbackSeverity.ERROR, BodyPart.ELBOW)
    }

    @Test
    fun `shoulder elbow offset follows good warning error boundaries`() {
        assertTrue(analyzer().analyze(frame(1_000L, shoulderElbowOffset = 0.10)).feedback.isEmpty())

        val warning = analyzer().analyze(frame(1_000L, shoulderElbowOffset = 0.12))
        assertFeedback(warning, PlankFeedbackCode.ELBOW_ALIGNMENT, FeedbackSeverity.WARNING, BodyPart.SHOULDER)
        assertEquals(PlankPhase.HOLDING, warning.phase)

        val error = analyzer().analyze(frame(1_000L, shoulderElbowOffset = 0.151))
        assertFeedback(error, PlankFeedbackCode.ELBOW_ALIGNMENT, FeedbackSeverity.ERROR, BodyPart.SHOULDER)
        assertEquals(PlankPhase.READY, error.phase)
    }

    @Test
    fun `body angle follows 170 and 165 boundaries`() {
        assertTrue(analyzer().analyze(frame(1_000L, bodyAngle = 170.0)).feedback.isEmpty())
        assertFeedback(
            analyzer().analyze(frame(1_000L, bodyAngle = 165.0)),
            PlankFeedbackCode.BODY_MISALIGNMENT,
            FeedbackSeverity.WARNING,
            BodyPart.HIP
        )
        assertFeedback(
            analyzer().analyze(frame(1_000L, bodyAngle = 164.0)),
            PlankFeedbackCode.BODY_MISALIGNMENT,
            FeedbackSeverity.ERROR,
            BodyPart.HIP
        )
    }

    @Test
    fun `knee angle follows 165 and 150 boundaries`() {
        assertTrue(analyzer().analyze(frame(1_000L, kneeAngle = 165.0)).feedback.isEmpty())
        assertFeedback(
            analyzer().analyze(frame(1_000L, kneeAngle = 150.0)),
            PlankFeedbackCode.KNEE_BENT,
            FeedbackSeverity.WARNING,
            BodyPart.KNEE
        )
        assertFeedback(
            analyzer().analyze(frame(1_000L, kneeAngle = 149.0)),
            PlankFeedbackCode.KNEE_BENT,
            FeedbackSeverity.ERROR,
            BodyPart.KNEE
        )
    }

    @Test
    fun `multiple feedback returns all metrics and error pauses hold`() {
        val analyzer = analyzer()

        val warningOnly = analyzer.analyze(frame(1_000L, shoulderElbowOffset = 0.12, bodyAngle = 165.0, kneeAngle = 150.0))
        assertEquals(3, warningOnly.feedback.size)
        assertEquals(PlankPhase.HOLDING, warningOnly.phase)

        val error = analyzer.analyze(frame(2_000L, shoulderElbowOffset = 0.12, bodyAngle = 160.0, kneeAngle = 150.0))
        assertEquals(3, error.feedback.size)
        assertEquals(PlankPhase.READY, error.phase)
        assertEquals(0L, error.holdDurationMs)
    }

    @Test
    fun `posture error pauses and good recovery starts a new interval`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L))
        analyzer.analyze(frame(2_000L))
        val error = analyzer.analyze(frame(3_000L, bodyAngle = 160.0))
        assertEquals(1_000L, error.holdDurationMs)
        assertEquals(PoseTrackingStatus.TRACKING, error.trackingStatus)
        assertEquals(PlankPhase.READY, error.phase)

        assertEquals(1_000L, analyzer.analyze(frame(4_000L)).holdDurationMs)
        assertEquals(2_000L, analyzer.analyze(frame(5_000L)).holdDurationMs)
    }

    @Test
    fun `low confidence and missing landmarks pause without changing selected side`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.analyze(frame(2_000L, leftConfidence = 0.9f, rightConfidence = 0.7f))
        val low = analyzer.analyze(frame(3_000L, leftConfidence = 0.1f, rightConfidence = 0.99f))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, low.trackingStatus)
        assertEquals(1_000L, low.holdDurationMs)

        val source = frame(4_000L, leftConfidence = 0.9f, rightConfidence = 0.99f)
        val missing = analyzer.analyze(source.copy(points = source.points - PoseLandmark.LEFT_WRIST))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, missing.trackingStatus)

        assertEquals(1_000L, analyzer.analyze(frame(5_000L, leftConfidence = 0.9f, rightConfidence = 0.99f)).holdDurationMs)
        assertEquals(2_000L, analyzer.analyze(frame(6_000L, leftConfidence = 0.9f, rightConfidence = 0.99f)).holdDurationMs)
    }

    @Test
    fun `side selection supports left right confidence and tie policies`() {
        val leftOnly = analyzer()
        assertEquals(PlankPhase.HOLDING, leftOnly.analyze(frame(1_000L, leftConfidence = 0.9f, rightConfidence = 0.1f)).phase)

        val rightOnly = analyzer()
        assertEquals(PlankPhase.HOLDING, rightOnly.analyze(frame(1_000L, leftConfidence = 0.1f, rightConfidence = 0.9f)).phase)

        val higherRight = analyzer()
        higherRight.analyze(frame(1_000L, leftConfidence = 0.7f, rightConfidence = 0.9f, leftBodyAngle = 160.0, rightBodyAngle = 175.0))
        assertEquals(PlankPhase.HOLDING, higherRight.analyze(frame(2_000L, leftConfidence = 0.7f, rightConfidence = 0.9f, leftBodyAngle = 160.0, rightBodyAngle = 175.0)).phase)

        val tie = analyzer()
        tie.analyze(frame(1_000L, leftConfidence = 0.9f, rightConfidence = 0.9f, leftBodyAngle = 175.0, rightBodyAngle = 160.0))
        assertEquals(PlankPhase.HOLDING, tie.analyze(frame(2_000L, leftConfidence = 0.9f, rightConfidence = 0.9f, leftBodyAngle = 175.0, rightBodyAngle = 160.0)).phase)
    }

    @Test
    fun `null confidence is allowed and feedback is frame local`() {
        val analyzer = analyzer()
        val source = frame(1_000L, bodyAngle = 160.0)
        val visibilityNull = source.copy(points = source.points + (
            PoseLandmark.LEFT_WRIST to source.points.getValue(PoseLandmark.LEFT_WRIST).copy(visibility = null)
        ))
        assertFeedback(analyzer.analyze(visibilityNull), PlankFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.ERROR, BodyPart.HIP)

        val presenceNull = source.copy(points = source.points + (
            PoseLandmark.LEFT_WRIST to source.points.getValue(PoseLandmark.LEFT_WRIST).copy(presence = null)
        ))
        assertFeedback(analyzer.analyze(presenceNull), PlankFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.ERROR, BodyPart.HIP)
        assertTrue(analyzer.analyze(frame(2_000L)).feedback.isEmpty())
    }

    @Test
    fun `invalid geometry pauses safely without locking an invalid first side`() {
        val invalidFirstAnalyzer = analyzer()
        val source = frame(1_000L)
        val zeroTorso = source.copy(points = source.points + (
            PoseLandmark.LEFT_HIP to source.points.getValue(PoseLandmark.LEFT_SHOULDER).copy(landmark = PoseLandmark.LEFT_HIP)
        ))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, invalidFirstAnalyzer.analyze(zeroTorso).trackingStatus)
        val recoveredOnRight = invalidFirstAnalyzer.analyze(
            frame(2_000L, leftConfidence = 0.1f, rightConfidence = 0.9f),
        )
        assertEquals(PoseTrackingStatus.TRACKING, recoveredOnRight.trackingStatus)
        assertEquals(PlankPhase.HOLDING, recoveredOnRight.phase)

        val analyzer = analyzer()
        analyzer.analyze(frame(1_000L))
        val nan = source.copy(points = source.points + (
            PoseLandmark.LEFT_HIP to source.points.getValue(PoseLandmark.LEFT_HIP).copy(x = Float.NaN)
        ))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(nan).trackingStatus)
        val infinity = source.copy(points = source.points + (
            PoseLandmark.LEFT_ANKLE to source.points.getValue(PoseLandmark.LEFT_ANKLE).copy(y = Float.POSITIVE_INFINITY)
        ))
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(infinity).trackingStatus)
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, analyzer.analyze(source.copy(sourceWidth = 0)).trackingStatus)
    }

    @Test
    fun `reset clears duration side timestamp anchor and phase`() {
        val analyzer = analyzer()

        analyzer.analyze(frame(1_000L, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.analyze(frame(2_000L, leftConfidence = 0.9f, rightConfidence = 0.7f))
        analyzer.reset()

        val firstAfterReset = analyzer.analyze(frame(3_000L, leftConfidence = 0.1f, rightConfidence = 0.9f))
        assertEquals(PlankPhase.HOLDING, firstAfterReset.phase)
        assertEquals(0L, firstAfterReset.holdDurationMs)
        assertEquals(1_000L, analyzer.analyze(frame(4_000L, leftConfidence = 0.1f, rightConfidence = 0.9f)).holdDurationMs)
    }

    private fun assertFeedback(
        result: com.scare.app.analysis.common.FrameAnalysisResult,
        code: PlankFeedbackCode,
        severity: FeedbackSeverity,
        target: BodyPart
    ) {
        assertTrue(result.feedback.any { it.code == code && it.severity == severity && it.target == target })
    }

    private fun frame(
        timestampMs: Long,
        elbowAngle: Double = 90.0,
        shoulderElbowOffset: Double = 0.0,
        bodyAngle: Double = 175.0,
        kneeAngle: Double = 170.0,
        leftBodyAngle: Double = bodyAngle,
        rightBodyAngle: Double = bodyAngle,
        leftConfidence: Float? = 0.9f,
        rightConfidence: Float? = 0.9f
    ): PoseFrame {
        val points = sidePoints(PlankSide.LEFT, elbowAngle, shoulderElbowOffset, leftBodyAngle, kneeAngle, leftConfidence) +
                sidePoints(PlankSide.RIGHT, elbowAngle, shoulderElbowOffset, rightBodyAngle, kneeAngle, rightConfidence)
        return PoseFrameFixture.frame(timestampMs, points.associateBy { it.landmark }, 1_000, 1_000)
    }

    private fun sidePoints(
        side: PlankSide,
        elbowAngle: Double,
        shoulderElbowOffset: Double,
        bodyAngle: Double,
        kneeAngle: Double,
        confidence: Float?
    ): List<PosePoint> {
        val hipX = if (side == PlankSide.LEFT) 0.50 else 0.55
        val hipY = 0.50
        val shoulderX = hipX - 0.10
        val shoulderY = 0.40
        val torsoDx = shoulderX - hipX
        val torsoDy = shoulderY - hipY
        val torsoLength = sqrt(torsoDx * torsoDx + torsoDy * torsoDy)
        val bodyRadians = Math.toRadians(bodyAngle)
        val ankleX = hipX + 0.20 * (cos(bodyRadians) * torsoDx / torsoLength - sin(bodyRadians) * torsoDy / torsoLength)
        val ankleY = hipY + 0.20 * (sin(bodyRadians) * torsoDx / torsoLength + cos(bodyRadians) * torsoDy / torsoLength)

        val elbowX = shoulderX + shoulderElbowOffset * torsoLength
        val elbowY = shoulderY + 0.08
        val shoulderVectorX = shoulderX - elbowX
        val shoulderVectorY = shoulderY - elbowY
        val elbowRadians = Math.toRadians(elbowAngle)
        val wristX = elbowX + cos(elbowRadians) * shoulderVectorX - sin(elbowRadians) * shoulderVectorY
        val wristY = elbowY + sin(elbowRadians) * shoulderVectorX + cos(elbowRadians) * shoulderVectorY

        val chordX = ankleX - hipX
        val chordY = ankleY - hipY
        val chordLength = sqrt(chordX * chordX + chordY * chordY)
        val kneeHeight = (chordLength / 2.0) / tan(Math.toRadians(kneeAngle) / 2.0)
        val kneeX = (hipX + ankleX) / 2.0 - chordY / chordLength * kneeHeight
        val kneeY = (hipY + ankleY) / 2.0 + chordX / chordLength * kneeHeight

        val landmarks = when (side) {
            PlankSide.LEFT -> listOf(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
            PlankSide.RIGHT -> listOf(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
        }
        return listOf(
            point(landmarks[0], shoulderX, shoulderY, confidence),
            point(landmarks[1], elbowX, elbowY, confidence),
            point(landmarks[2], wristX, wristY, confidence),
            point(landmarks[3], hipX, hipY, confidence),
            point(landmarks[4], kneeX, kneeY, confidence),
            point(landmarks[5], ankleX, ankleY, confidence)
        )
    }

    private fun point(landmark: PoseLandmark, x: Double, y: Double, confidence: Float?) =
        PoseFrameFixture.point(landmark, x.toFloat(), y.toFloat(), 0f, confidence, confidence)

    private fun emptyFrame(timestampMs: Long) = PoseFrameFixture.frame(timestampMs, emptyMap(), 1_000, 1_000)

    private fun analyzer() = PlankAnalyzer(
        poseQualityThresholds = PoseQualityThresholds(minVisibility = 0.5f, minPresence = 0.5f)
    )
}
