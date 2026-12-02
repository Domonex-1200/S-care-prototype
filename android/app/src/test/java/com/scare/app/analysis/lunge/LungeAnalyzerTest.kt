package com.scare.app.analysis.lunge

import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LungeAnalyzerTest {
    @Test
    fun `camera lunge accepts the small depth margin without counting a shallow bend`() {
        for ((angle, expected) in listOf(112.0 to 1, 114.0 to 1, 116.0 to 1, 116.5 to 0, 130.0 to 0)) {
            val analyzer = LungeAnalyzer(PoseQualityThresholds(0.5f, 0.5f), LungeThresholds.CAMERA_PILOT)
            val top = topFrame(1_000, leftAnkleX = 0.75f)
            analyzer.analyze(top)
            analyzer.analyze(leftFrame(1_150, angle))
            assertEquals("front knee at $angle degrees", expected,
                analyzer.analyze(top.copy(timestampMs = 1_300)).repetitionCount)
        }
    }

    @Test
    fun `fast lunge accepts visible knees and one shoulder`() {
        val analyzer = analyzer()
        analyzer.analyze(topFrame(1_000))
        val bottom = leftFrame(1_140, 95.0).let { it.copy(points = it.points - PoseLandmark.RIGHT_SHOULDER) }
        assertEquals(LungePhase.BOTTOM, analyzer.analyze(bottom).phase)
        assertEquals(1, analyzer.analyze(topFrame(1_280, leftAnkleX = 0.75f)).repetitionCount)
    }

    @Test
    fun `top frame prepares repetition tracking`() {
        val result = analyzer().analyze(topFrame(1_000L))

        assertEquals(PoseTrackingStatus.TRACKING, result.trackingStatus)
        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(0, result.repetitionCount)
        assertNull(result.holdDurationMs)
    }

    @Test
    fun `left front leg completes one repetition`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        assertEquals(LungePhase.DESCENDING, analyzer.analyze(leftFrame(1_100L, 120.0)).phase)
        assertEquals(LungePhase.BOTTOM, analyzer.analyze(leftFrame(1_200L, 100.0)).phase)
        assertEquals(LungePhase.ASCENDING, analyzer.analyze(leftFrame(1_300L, 120.0)).phase)

        val result = analyzer.analyze(topFrame(1_400L, leftAnkleX = 0.75f))

        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(1, result.repetitionCount)
    }

    @Test
    fun `right front leg completes one repetition`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(rightFrame(1_100L, 120.0))
        analyzer.analyze(rightFrame(1_200L, 100.0))
        analyzer.analyze(rightFrame(1_300L, 120.0))

        val result = analyzer.analyze(topFrame(1_400L, rightAnkleX = 0.75f))

        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(1, result.repetitionCount)
    }

    @Test
    fun `completed left then right lunge counts two repetitions`() {
        val analyzer = analyzer()

        completeLeftRepetition(analyzer, 1_000L)
        completeRightRepetition(analyzer, 2_000L)

        assertEquals(2, analyzer.analyze(topFrame(2_500L)).repetitionCount)
    }

    @Test
    fun `returning to top without bottom creates insufficient depth feedback`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))

        val result = analyzer.analyze(topFrame(1_200L, leftAnkleX = 0.75f))

        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(0, result.repetitionCount)
        assertEquals(
            LungeFeedbackCode.INSUFFICIENT_DEPTH,
            result.feedback.single().code
        )
        assertEquals(FeedbackSeverity.WARNING, result.feedback.single().severity)
        assertEquals(BodyPart.KNEE, result.feedback.single().target)
    }

    @Test
    fun `trunk feedback follows 10 and 20 degree boundaries at bottom`() {
        assertTrue(bottomResultWithInclination(10.0).feedback.isEmpty())

        val twentyDegrees = bottomResultWithInclination(20.0).feedback.single()
        assertEquals(LungeFeedbackCode.EXCESSIVE_FORWARD_LEAN, twentyDegrees.code)
        assertEquals(FeedbackSeverity.WARNING, twentyDegrees.severity)
        assertEquals(BodyPart.TORSO, twentyDegrees.target)

        val overTwentyDegrees = bottomResultWithInclination(21.0).feedback.single()
        assertEquals(FeedbackSeverity.ERROR, overTwentyDegrees.severity)
    }

    @Test
    fun `backward trunk lean does not create forward lean feedback`() {
        val result = bottomResultWithInclination(-25.0)

        assertTrue(
            result.feedback.none {
                it.code == LungeFeedbackCode.EXCESSIVE_FORWARD_LEAN
            }
        )
    }

    @Test
    fun `deep lunge is a valid bottom rather than an invalid repetition`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))

        val result = analyzer.analyze(leftFrame(1_200L, 65.0))

        assertEquals(LungePhase.BOTTOM, result.phase)
        assertTrue(result.feedback.none { it.code == LungeFeedbackCode.INSUFFICIENT_DEPTH })
    }

    @Test
    fun `no pose and low confidence preserve locked front leg progress`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))

        val noPose = analyzer.analyze(emptyFrame(1_200L))
        assertEquals(PoseTrackingStatus.NO_POSE, noPose.trackingStatus)
        assertNull(noPose.phase)
        assertEquals(0, noPose.repetitionCount)

        val lostLeft = analyzer.analyze(
            leftFrame(1_300L, 90.0, leftConfidence = 0.1f, rightConfidence = 0.9f)
        )
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, lostLeft.trackingStatus)
        assertNull(lostLeft.phase)

        val recovered = analyzer.analyze(leftFrame(1_400L, 90.0))
        assertEquals(PoseTrackingStatus.TRACKING, recovered.trackingStatus)
        assertEquals(LungePhase.BOTTOM, recovered.phase)
    }

    @Test
    fun `front leg remains locked until repetition returns to top`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))

        val oppositeLegMovesFurtherForward = lungeFrame(
            timestampMs = 1_200L,
            leftKneeAngle = 120.0,
            rightKneeAngle = 90.0,
            leftAnkleX = 0.55f,
            rightAnkleX = 0.80f
        )

        val result = analyzer.analyze(oppositeLegMovesFurtherForward)

        assertEquals(LungePhase.DESCENDING, result.phase)
        assertEquals(0, result.repetitionCount)
    }

    @Test
    fun `ankle tie does not select a front leg or leave top`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))

        val result = analyzer.analyze(
            lungeFrame(
                timestampMs = 1_100L,
                leftKneeAngle = 120.0,
                rightKneeAngle = 120.0,
                leftAnkleX = 0.50f,
                rightAnkleX = 0.50f
            )
        )

        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(0, result.repetitionCount)
    }

    @Test
    fun `bottom and top hold frames do not duplicate repetition count`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))
        analyzer.analyze(leftFrame(1_200L, 90.0))
        val heldBottom = analyzer.analyze(leftFrame(1_300L, 90.0))
        assertEquals(LungePhase.BOTTOM, heldBottom.phase)
        assertEquals(0, heldBottom.repetitionCount)

        analyzer.analyze(leftFrame(1_400L, 120.0))
        val completed = analyzer.analyze(topFrame(1_500L, leftAnkleX = 0.75f))
        val heldTop = analyzer.analyze(topFrame(1_600L))

        assertEquals(1, completed.repetitionCount)
        assertEquals(LungePhase.TOP, heldTop.phase)
        assertEquals(1, heldTop.repetitionCount)
    }

    @Test
    fun `low confidence during ascending preserves one eventual repetition`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))
        analyzer.analyze(leftFrame(1_200L, 90.0))
        analyzer.analyze(leftFrame(1_300L, 120.0))

        val lostTracking = analyzer.analyze(
            leftFrame(1_400L, 140.0, leftConfidence = 0.1f)
        )
        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, lostTracking.trackingStatus)
        assertEquals(0, lostTracking.repetitionCount)

        val completed = analyzer.analyze(topFrame(1_500L, leftAnkleX = 0.75f))
        val heldTop = analyzer.analyze(topFrame(1_600L))

        assertEquals(LungePhase.TOP, completed.phase)
        assertEquals(1, completed.repetitionCount)
        assertEquals(1, heldTop.repetitionCount)
    }

    @Test
    fun `100 and 160 degree phase boundaries follow policy`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L, leftKneeAngle = 160.0, rightKneeAngle = 160.0))
        analyzer.analyze(leftFrame(1_100L, 120.0))

        assertEquals(LungePhase.BOTTOM, analyzer.analyze(leftFrame(1_200L, 100.0)).phase)
        assertEquals(LungePhase.ASCENDING, analyzer.analyze(leftFrame(1_300L, 100.1)).phase)

        val result = analyzer.analyze(topFrame(1_400L, leftAnkleX = 0.75f, leftKneeAngle = 160.0, rightKneeAngle = 160.0))
        assertEquals(LungePhase.TOP, result.phase)
        assertEquals(1, result.repetitionCount)
    }

    @Test
    fun `reset clears phase count readiness and front leg lock`() {
        val analyzer = analyzer()

        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))
        analyzer.reset()

        val bottomStart = analyzer.analyze(leftFrame(1_200L, 90.0))
        assertNull(bottomStart.phase)
        assertEquals(0, bottomStart.repetitionCount)

        val ready = analyzer.analyze(topFrame(1_300L))
        assertEquals(LungePhase.TOP, ready.phase)
        assertEquals(0, ready.repetitionCount)
    }

    @Test
    fun `degenerate coordinates return low confidence without crashing`() {
        val analyzer = analyzer()
        val frame = leftFrame(1_000L, 120.0)
        val leftKnee = frame.points.getValue(PoseLandmark.LEFT_KNEE)

        val degenerate = frame.copy(
            points = frame.points + (
                PoseLandmark.LEFT_HIP to leftKnee.copy(landmark = PoseLandmark.LEFT_HIP)
            )
        )

        val result = analyzer.analyze(degenerate)

        assertEquals(PoseTrackingStatus.LOW_CONFIDENCE, result.trackingStatus)
        assertNull(result.phase)
    }

    private fun bottomResultWithInclination(inclinationDeg: Double) = analyzer().let { analyzer ->
        analyzer.analyze(topFrame(1_000L))
        analyzer.analyze(leftFrame(1_100L, 120.0))
        analyzer.analyze(leftFrame(1_200L, 90.0, trunkInclinationDeg = inclinationDeg))
    }

    private fun completeLeftRepetition(analyzer: LungeAnalyzer, startTimestampMs: Long) {
        analyzer.analyze(topFrame(startTimestampMs))
        analyzer.analyze(leftFrame(startTimestampMs + 100L, 120.0))
        analyzer.analyze(leftFrame(startTimestampMs + 200L, 90.0))
        analyzer.analyze(leftFrame(startTimestampMs + 300L, 120.0))
        analyzer.analyze(topFrame(startTimestampMs + 400L, leftAnkleX = 0.75f))
    }

    private fun completeRightRepetition(analyzer: LungeAnalyzer, startTimestampMs: Long) {
        analyzer.analyze(rightFrame(startTimestampMs, 120.0))
        analyzer.analyze(rightFrame(startTimestampMs + 100L, 90.0))
        analyzer.analyze(rightFrame(startTimestampMs + 200L, 120.0))
        analyzer.analyze(topFrame(startTimestampMs + 300L, rightAnkleX = 0.75f))
    }

    private fun topFrame(
        timestampMs: Long,
        leftAnkleX: Float = 0.50f,
        rightAnkleX: Float = 0.50f,
        leftKneeAngle: Double = 170.0,
        rightKneeAngle: Double = 170.0
    ) = lungeFrame(
        timestampMs = timestampMs,
        leftKneeAngle = leftKneeAngle,
        rightKneeAngle = rightKneeAngle,
        leftAnkleX = leftAnkleX,
        rightAnkleX = rightAnkleX
    )

    private fun leftFrame(
        timestampMs: Long,
        leftKneeAngle: Double,
        leftConfidence: Float = 0.9f,
        rightConfidence: Float = 0.9f,
        trunkInclinationDeg: Double = 0.0
    ) = lungeFrame(
        timestampMs = timestampMs,
        leftKneeAngle = leftKneeAngle,
        rightKneeAngle = 170.0,
        leftAnkleX = 0.75f,
        rightAnkleX = 0.40f,
        leftConfidence = leftConfidence,
        rightConfidence = rightConfidence,
        leftTrunkInclinationDeg = trunkInclinationDeg
    )

    private fun rightFrame(
        timestampMs: Long,
        rightKneeAngle: Double
    ) = lungeFrame(
        timestampMs = timestampMs,
        leftKneeAngle = 170.0,
        rightKneeAngle = rightKneeAngle,
        leftAnkleX = 0.40f,
        rightAnkleX = 0.75f
    )

    private fun lungeFrame(
        timestampMs: Long,
        leftKneeAngle: Double,
        rightKneeAngle: Double,
        leftAnkleX: Float,
        rightAnkleX: Float,
        leftConfidence: Float = 0.9f,
        rightConfidence: Float = 0.9f,
        leftTrunkInclinationDeg: Double = 0.0
    ): PoseFrame {
        val left = legPoints(
            leg = LungeLeg.LEFT,
            kneeAngle = leftKneeAngle,
            ankleX = leftAnkleX,
            kneeY = 0.60f,
            trunkInclinationDeg = leftTrunkInclinationDeg,
            confidence = leftConfidence
        )
        val right = legPoints(
            leg = LungeLeg.RIGHT,
            kneeAngle = rightKneeAngle,
            ankleX = rightAnkleX,
            kneeY = 0.60f,
            trunkInclinationDeg = 0.0,
            confidence = rightConfidence
        )

        return PoseFrameFixture.frame(
            timestampMs = timestampMs,
            points = (left + right).associateBy { it.landmark },
            sourceWidth = 1_000,
            sourceHeight = 1_000
        )
    }

    private fun legPoints(
        leg: LungeLeg,
        kneeAngle: Double,
        ankleX: Float,
        kneeY: Float,
        trunkInclinationDeg: Double,
        confidence: Float
    ): List<com.scare.app.pose.PosePoint> {
        val radians = Math.toRadians(kneeAngle)
        val thighLength = 0.15
        val kneeX = ankleX
        val hipX = kneeX + (sin(radians) * thighLength).toFloat()
        val hipY = kneeY + (cos(radians) * thighLength).toFloat()
        val trunkRadians = Math.toRadians(trunkInclinationDeg)
        val shoulderX = hipX + (sin(trunkRadians) * 0.15).toFloat()
        val shoulderY = hipY - (cos(trunkRadians) * 0.15).toFloat()

        val landmarks = when (leg) {
            LungeLeg.LEFT -> listOf(
                PoseLandmark.LEFT_SHOULDER,
                PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_KNEE,
                PoseLandmark.LEFT_ANKLE
            )
            LungeLeg.RIGHT -> listOf(
                PoseLandmark.RIGHT_SHOULDER,
                PoseLandmark.RIGHT_HIP,
                PoseLandmark.RIGHT_KNEE,
                PoseLandmark.RIGHT_ANKLE
            )
        }

        return listOf(
            point(landmarks[0], shoulderX, shoulderY, confidence),
            point(landmarks[1], hipX, hipY, confidence),
            point(landmarks[2], kneeX, kneeY, confidence),
            point(landmarks[3], ankleX, 0.82f, confidence)
        )
    }

    private fun point(landmark: PoseLandmark, x: Float, y: Float, confidence: Float) =
        PoseFrameFixture.point(
            landmark = landmark,
            x = x,
            y = y,
            z = 0f,
            visibility = confidence,
            presence = confidence
        )

    private fun emptyFrame(timestampMs: Long) = PoseFrameFixture.frame(
        timestampMs = timestampMs,
        points = emptyMap(),
        sourceWidth = 1_000,
        sourceHeight = 1_000
    )

    private fun analyzer() = LungeAnalyzer(
        poseQualityThresholds = PoseQualityThresholds(
            minVisibility = 0.5f,
            minPresence = 0.5f
        )
    )
}
