package com.scare.app.analysis.squat

import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.fixture.PoseFrameFixture
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.scare.app.analysis.common.AngleCalculator
import kotlin.math.cos
import kotlin.math.sin
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.FeedbackSeverity
import org.junit.Assert.assertTrue


class SquatAnalyzerTest {

    private val poseQualityThresholds =
        PoseQualityThresholds(
            minVisibility = 0.7f,
            minPresence = 0.7f
        )

    private fun createAnalyzer() =
        SquatAnalyzer(
            poseQualityThresholds = poseQualityThresholds
        )

    @Test
    fun `complete squat increments repetition count`() {
        val analyzer = createAnalyzer()

        val top =
            analyzer.analyze(
                frame(
                    timestampMs = 1000L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            top.phase
        )
        assertEquals(
            0,
            top.repetitionCount
        )

        val descending =
            analyzer.analyze(
                frame(
                    timestampMs = 1100L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.DESCENDING,
            descending.phase
        )

        val bottom =
            analyzer.analyze(
                frame(
                    timestampMs = 1200L,
                    posture = Posture.BOTTOM
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            bottom.phase
        )

        val ascending =
            analyzer.analyze(
                frame(
                    timestampMs = 1300L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.ASCENDING,
            ascending.phase
        )

        val completed =
            analyzer.analyze(
                frame(
                    timestampMs = 1400L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            completed.phase
        )
        assertEquals(
            1,
            completed.repetitionCount
        )

        assertTrue(
            completed.feedback.isEmpty()
        )
    }

    @Test
    fun `shallow squat does not increment repetition count`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        val result =
            analyzer.analyze(
                frame(
                    timestampMs = 1200L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            result.phase
        )
        assertEquals(
            0,
            result.repetitionCount
        )

        assertEquals(
            1,
            result.feedback.size
        )

        val feedback =
            result.feedback.single()

        assertEquals(
            SquatFeedbackCode.TOO_SHALLOW,
            feedback.code
        )

        assertEquals(
            FeedbackSeverity.WARNING,
            feedback.severity
        )

        assertEquals(
            BodyPart.KNEE,
            feedback.target
        )
    }

    @Test
    fun `starting from bottom does not count repetition`() {
        val analyzer = createAnalyzer()

        val bottom =
            analyzer.analyze(
                frame(
                    timestampMs = 1000L,
                    posture = Posture.BOTTOM
                )
            )

        assertNull(bottom.phase)
        assertEquals(
            0,
            bottom.repetitionCount
        )

        val top =
            analyzer.analyze(
                frame(
                    timestampMs = 1100L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            top.phase
        )
        assertEquals(
            0,
            top.repetitionCount
        )
    }

    @Test
    fun `reset clears phase preparation and repetition count`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1200L,
                posture = Posture.BOTTOM
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1300L,
                posture = Posture.MIDDLE
            )
        )

        val completed =
            analyzer.analyze(
                frame(
                    timestampMs = 1400L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            1,
            completed.repetitionCount
        )

        analyzer.reset()

        val afterReset =
            analyzer.analyze(
                frame(
                    timestampMs = 2000L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            afterReset.phase
        )
        assertEquals(
            0,
            afterReset.repetitionCount
        )
    }

    @Test
    fun `empty pose returns no pose without changing repetition count`() {
        val analyzer = createAnalyzer()

        val emptyFrame =
            PoseFrameFixture.frame(
                timestampMs = 1000L,
                points = emptyMap(),
                sourceWidth = 1000,
                sourceHeight = 1000
            )

        val result =
            analyzer.analyze(emptyFrame)

        assertEquals(
            PoseTrackingStatus.NO_POSE,
            result.trackingStatus
        )
        assertNull(result.phase)
        assertEquals(
            0,
            result.repetitionCount
        )
    }

    @Test
    fun `low confidence frames do not change phase or repetition count`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        val descending =
            analyzer.analyze(
                frame(
                    timestampMs = 1100L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.DESCENDING,
            descending.phase
        )

        val lowConfidenceDescending =
            analyzer.analyze(
                lowConfidenceFrame(
                    timestampMs = 1200L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            PoseTrackingStatus.LOW_CONFIDENCE,
            lowConfidenceDescending.trackingStatus
        )
        assertNull(
            lowConfidenceDescending.phase
        )
        assertEquals(
            0,
            lowConfidenceDescending.repetitionCount
        )

        val bottom =
            analyzer.analyze(
                frame(
                    timestampMs = 1300L,
                    posture = Posture.BOTTOM
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            bottom.phase
        )

        val lowConfidenceBottom =
            analyzer.analyze(
                lowConfidenceFrame(
                    timestampMs = 1400L,
                    posture = Posture.BOTTOM
                )
            )

        assertEquals(
            PoseTrackingStatus.LOW_CONFIDENCE,
            lowConfidenceBottom.trackingStatus
        )
        assertNull(
            lowConfidenceBottom.phase
        )
        assertEquals(
            0,
            lowConfidenceBottom.repetitionCount
        )

        val ascending =
            analyzer.analyze(
                frame(
                    timestampMs = 1500L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.ASCENDING,
            ascending.phase
        )

        val lowConfidenceAscending =
            analyzer.analyze(
                lowConfidenceFrame(
                    timestampMs = 1600L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            PoseTrackingStatus.LOW_CONFIDENCE,
            lowConfidenceAscending.trackingStatus
        )
        assertNull(
            lowConfidenceAscending.phase
        )
        assertEquals(
            0,
            lowConfidenceAscending.repetitionCount
        )

        val completed =
            analyzer.analyze(
                frame(
                    timestampMs = 1700L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            completed.phase
        )
        assertEquals(
            1,
            completed.repetitionCount
        )
    }

    @Test
    fun `threshold boundaries and deep squat keep valid phase flow`() {

        val topBoundaryFrame =
            frameForKneeAngle(
                timestampMs = 1000L,
                kneeAngleDeg = 160.0
            )

        val bottomBoundaryFrame =
            frameForKneeAngle(
                timestampMs = 1200L,
                kneeAngleDeg = 100.0
            )

        val actualTopAngle =
            kneeAngle(
                frame = topBoundaryFrame,
                side = SquatSide.LEFT
            )

        val actualBottomAngle =
            kneeAngle(
                frame = bottomBoundaryFrame,
                side = SquatSide.LEFT
            )

        assertEquals(
            160.0,
            actualTopAngle,
            0.1
        )

        assertEquals(
            100.0,
            actualBottomAngle,
            0.1
        )

        val boundaryThresholds =
            SquatThresholds.INITIAL.copy(
                kneeTopMinDeg = actualTopAngle,
                kneeBottomMaxDeg = actualBottomAngle
            )

        val analyzer =
            SquatAnalyzer(
                poseQualityThresholds =
                    poseQualityThresholds,
                thresholds =
                    boundaryThresholds
            )

        val top =
            analyzer.analyze(
                topBoundaryFrame
            )

        assertEquals(
            SquatPhase.TOP,
            top.phase
        )

        val descending =
            analyzer.analyze(
                frameForKneeAngle(
                    timestampMs = 1100L,
                    kneeAngleDeg = 130.0
                )
            )

        assertEquals(
            SquatPhase.DESCENDING,
            descending.phase
        )

        val bottom =
            analyzer.analyze(
                bottomBoundaryFrame
            )

        assertEquals(
            SquatPhase.BOTTOM,
            bottom.phase
        )

        val deepBottom =
            analyzer.analyze(
                frameForKneeAngle(
                    timestampMs = 1300L,
                    kneeAngleDeg = 60.0
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            deepBottom.phase
        )
        assertEquals(
            0,
            deepBottom.repetitionCount
        )

        val ascending =
            analyzer.analyze(
                frameForKneeAngle(
                    timestampMs = 1400L,
                    kneeAngleDeg = 120.0
                )
            )

        assertEquals(
            SquatPhase.ASCENDING,
            ascending.phase
        )

        val completed =
            analyzer.analyze(
                frameForKneeAngle(
                    timestampMs = 1500L,
                    kneeAngleDeg = 160.0
                )
            )

        assertEquals(
            SquatPhase.TOP,
            completed.phase
        )
        assertEquals(
            1,
            completed.repetitionCount
        )
    }

    @Test
    fun `bottom ascending bottom wobble does not increment repetition count`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        val firstBottom =
            analyzer.analyze(
                frame(
                    timestampMs = 1200L,
                    posture = Posture.BOTTOM
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            firstBottom.phase
        )

        val firstAscending =
            analyzer.analyze(
                frame(
                    timestampMs = 1300L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.ASCENDING,
            firstAscending.phase
        )
        assertEquals(
            0,
            firstAscending.repetitionCount
        )

        val secondBottom =
            analyzer.analyze(
                frame(
                    timestampMs = 1400L,
                    posture = Posture.BOTTOM
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            secondBottom.phase
        )
        assertEquals(
            0,
            secondBottom.repetitionCount
        )

        val secondAscending =
            analyzer.analyze(
                frame(
                    timestampMs = 1500L,
                    posture = Posture.MIDDLE
                )
            )

        assertEquals(
            SquatPhase.ASCENDING,
            secondAscending.phase
        )
        assertEquals(
            0,
            secondAscending.repetitionCount
        )

        val completed =
            analyzer.analyze(
                frame(
                    timestampMs = 1600L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            completed.phase
        )
        assertEquals(
            1,
            completed.repetitionCount
        )
    }

    @Test
    fun `reset then starting from bottom requires top preparation again`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1200L,
                posture = Posture.BOTTOM
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1300L,
                posture = Posture.MIDDLE
            )
        )

        val completed =
            analyzer.analyze(
                frame(
                    timestampMs = 1400L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            1,
            completed.repetitionCount
        )

        analyzer.reset()

        val bottomAfterReset =
            analyzer.analyze(
                frame(
                    timestampMs = 2000L,
                    posture = Posture.BOTTOM
                )
            )

        assertNull(
            bottomAfterReset.phase
        )
        assertEquals(
            0,
            bottomAfterReset.repetitionCount
        )

        val middleAfterReset =
            analyzer.analyze(
                frame(
                    timestampMs = 2100L,
                    posture = Posture.MIDDLE
                )
            )

        assertNull(
            middleAfterReset.phase
        )
        assertEquals(
            0,
            middleAfterReset.repetitionCount
        )

        val topAfterReset =
            analyzer.analyze(
                frame(
                    timestampMs = 2200L,
                    posture = Posture.TOP
                )
            )

        assertEquals(
            SquatPhase.TOP,
            topAfterReset.phase
        )
        assertEquals(
            0,
            topAfterReset.repetitionCount
        )
    }

    @Test
    fun `small trunk shank difference does not create trunk feedback`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        val result =
            analyzer.analyze(
                frameWithTrunkInclination(
                    timestampMs = 1200L,
                    trunkInclinationDeg = 10.0
                )
            )

        assertEquals(
            SquatPhase.BOTTOM,
            result.phase
        )

        assertTrue(
            result.feedback.none {
                it.code ==
                        SquatFeedbackCode.EXCESSIVE_TRUNK_LEAN
            }
        )
    }

    @Test
    fun `moderate trunk shank difference creates warning`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        val result =
            analyzer.analyze(
                frameWithTrunkInclination(
                    timestampMs = 1200L,
                    trunkInclinationDeg = 20.0
                )
            )

        val feedback =
            result.feedback.single {
                it.code ==
                        SquatFeedbackCode.EXCESSIVE_TRUNK_LEAN
            }

        assertEquals(
            FeedbackSeverity.WARNING,
            feedback.severity
        )

        assertEquals(
            BodyPart.TORSO,
            feedback.target
        )
    }

    @Test
    fun `large trunk shank difference creates error`() {
        val analyzer = createAnalyzer()

        analyzer.analyze(
            frame(
                timestampMs = 1000L,
                posture = Posture.TOP
            )
        )

        analyzer.analyze(
            frame(
                timestampMs = 1100L,
                posture = Posture.MIDDLE
            )
        )

        val result =
            analyzer.analyze(
                frameWithTrunkInclination(
                    timestampMs = 1200L,
                    trunkInclinationDeg = 30.0
                )
            )

        val feedback =
            result.feedback.single {
                it.code ==
                        SquatFeedbackCode.EXCESSIVE_TRUNK_LEAN
            }

        assertEquals(
            FeedbackSeverity.ERROR,
            feedback.severity
        )

        assertEquals(
            BodyPart.TORSO,
            feedback.target
        )
    }

    @Test
    fun `left side is selected when only left side has sufficient confidence`() {
        val analyzer = createAnalyzer()

        val result =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1000L,
                    posture = Posture.TOP,
                    leftConfidence = 0.9f,
                    rightConfidence = 0.1f
                )
            )

        assertEquals(
            PoseTrackingStatus.TRACKING,
            result.trackingStatus
        )

        assertEquals(
            SquatPhase.TOP,
            result.phase
        )

        assertEquals(
            0,
            result.repetitionCount
        )
    }

    @Test
    fun `right side is selected when only right side has sufficient confidence`() {
        val analyzer = createAnalyzer()

        val result =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1000L,
                    posture = Posture.TOP,
                    leftConfidence = 0.1f,
                    rightConfidence = 0.9f
                )
            )

        assertEquals(
            PoseTrackingStatus.TRACKING,
            result.trackingStatus
        )

        assertEquals(
            SquatPhase.TOP,
            result.phase
        )

        assertEquals(
            0,
            result.repetitionCount
        )
    }

    @Test
    fun `selected side does not switch when opposite side becomes better`() {
        val analyzer = createAnalyzer()

        val top =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1000L,
                    posture = Posture.TOP,
                    leftConfidence = 0.9f,
                    rightConfidence = 0.1f
                )
            )

        assertEquals(
            SquatPhase.TOP,
            top.phase
        )

        val descending =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1100L,
                    posture = Posture.MIDDLE,
                    leftConfidence = 0.9f,
                    rightConfidence = 0.1f
                )
            )

        assertEquals(
            SquatPhase.DESCENDING,
            descending.phase
        )

        val lostSelectedSide =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1200L,
                    posture = Posture.BOTTOM,
                    leftConfidence = 0.1f,
                    rightConfidence = 0.9f
                )
            )

        assertEquals(
            PoseTrackingStatus.LOW_CONFIDENCE,
            lostSelectedSide.trackingStatus
        )

        assertNull(
            lostSelectedSide.phase
        )

        assertEquals(
            0,
            lostSelectedSide.repetitionCount
        )

        val recovered =
            analyzer.analyze(
                frameWithSideConfidence(
                    timestampMs = 1300L,
                    posture = Posture.BOTTOM,
                    leftConfidence = 0.9f,
                    rightConfidence = 0.1f
                )
            )

        assertEquals(
            PoseTrackingStatus.TRACKING,
            recovered.trackingStatus
        )

        assertEquals(
            SquatPhase.BOTTOM,
            recovered.phase
        )

        assertEquals(
            0,
            recovered.repetitionCount
        )
    }

    private fun frame(
        timestampMs: Long,
        posture: Posture
    ): PoseFrame {

        val points =
            when (posture) {

                Posture.TOP ->
                    topPoints()

                Posture.MIDDLE ->
                    middlePoints()

                Posture.BOTTOM ->
                    bottomPoints()
            }

        return PoseFrameFixture.frame(
            timestampMs = timestampMs,
            points = points.associateBy {
                it.landmark
            },
            sourceWidth = 1000,
            sourceHeight = 1000
        )
    }

    private fun topPoints() =
        listOf(
            point(
                PoseLandmark.LEFT_SHOULDER,
                0.4f,
                0.2f
            ),
            point(
                PoseLandmark.RIGHT_SHOULDER,
                0.6f,
                0.2f
            ),
            point(
                PoseLandmark.LEFT_HIP,
                0.4f,
                0.4f
            ),
            point(
                PoseLandmark.RIGHT_HIP,
                0.6f,
                0.4f
            ),
            point(
                PoseLandmark.LEFT_KNEE,
                0.4f,
                0.6f
            ),
            point(
                PoseLandmark.RIGHT_KNEE,
                0.6f,
                0.6f
            ),
            point(
                PoseLandmark.LEFT_ANKLE,
                0.4f,
                0.8f
            ),
            point(
                PoseLandmark.RIGHT_ANKLE,
                0.6f,
                0.8f
            )
        )

    private fun middlePoints() =
        listOf(
            point(
                PoseLandmark.LEFT_SHOULDER,
                0.6f,
                0.4f
            ),
            point(
                PoseLandmark.RIGHT_SHOULDER,
                0.4f,
                0.4f
            ),
            point(
                PoseLandmark.LEFT_HIP,
                0.5f,
                0.5f
            ),
            point(
                PoseLandmark.RIGHT_HIP,
                0.5f,
                0.5f
            ),
            point(
                PoseLandmark.LEFT_KNEE,
                0.4f,
                0.6f
            ),
            point(
                PoseLandmark.RIGHT_KNEE,
                0.6f,
                0.6f
            ),
            point(
                PoseLandmark.LEFT_ANKLE,
                0.4f,
                0.8f
            ),
            point(
                PoseLandmark.RIGHT_ANKLE,
                0.6f,
                0.8f
            )
        )

    private fun bottomPoints() =
        listOf(
            point(
                PoseLandmark.LEFT_SHOULDER,
                0.5f,
                0.4f
            ),
            point(
                PoseLandmark.RIGHT_SHOULDER,
                0.5f,
                0.4f
            ),
            point(
                PoseLandmark.LEFT_HIP,
                0.5f,
                0.6f
            ),
            point(
                PoseLandmark.RIGHT_HIP,
                0.5f,
                0.6f
            ),
            point(
                PoseLandmark.LEFT_KNEE,
                0.4f,
                0.6f
            ),
            point(
                PoseLandmark.RIGHT_KNEE,
                0.6f,
                0.6f
            ),
            point(
                PoseLandmark.LEFT_ANKLE,
                0.4f,
                0.8f
            ),
            point(
                PoseLandmark.RIGHT_ANKLE,
                0.6f,
                0.8f
            )
        )

    private fun point(
        landmark: PoseLandmark,
        x: Float,
        y: Float
    ) =
        PoseFrameFixture.point(
            landmark = landmark,
            x = x,
            y = y,
            z = 0f,
            visibility = 0.9f,
            presence = 0.9f
        )

    private enum class Posture {
        TOP,
        MIDDLE,
        BOTTOM
    }

    private fun lowConfidenceFrame(
        timestampMs: Long,
        posture: Posture
    ): PoseFrame {

        val baseFrame =
            frame(
                timestampMs = timestampMs,
                posture = posture
            )

        val leftKnee =
            baseFrame.points.getValue(
                PoseLandmark.LEFT_KNEE
            )

        return baseFrame.copy(
            points =
                baseFrame.points +
                        (
                                PoseLandmark.LEFT_KNEE to
                                        leftKnee.copy(
                                            visibility = 0.1f
                                        )
                                )
        )
    }

    private fun frameForKneeAngle(
        timestampMs: Long,
        kneeAngleDeg: Double
    ): PoseFrame {

        val radians =
            Math.toRadians(
                kneeAngleDeg
            )

        val thighLength = 0.15

        val hipDx =
            (sin(radians) * thighLength)
                .toFloat()

        val hipDy =
            (cos(radians) * thighLength)
                .toFloat()

        val leftKneeX = 0.35f
        val rightKneeX = 0.65f
        val kneeY = 0.55f
        val ankleY = 0.75f

        val leftHipX =
            leftKneeX + hipDx

        val rightHipX =
            rightKneeX - hipDx

        val hipY =
            kneeY + hipDy

        val shoulderY =
            hipY - 0.15f

        val points =
            listOf(
                point(
                    PoseLandmark.LEFT_SHOULDER,
                    leftHipX,
                    shoulderY
                ),
                point(
                    PoseLandmark.RIGHT_SHOULDER,
                    rightHipX,
                    shoulderY
                ),
                point(
                    PoseLandmark.LEFT_HIP,
                    leftHipX,
                    hipY
                ),
                point(
                    PoseLandmark.RIGHT_HIP,
                    rightHipX,
                    hipY
                ),
                point(
                    PoseLandmark.LEFT_KNEE,
                    leftKneeX,
                    kneeY
                ),
                point(
                    PoseLandmark.RIGHT_KNEE,
                    rightKneeX,
                    kneeY
                ),
                point(
                    PoseLandmark.LEFT_ANKLE,
                    leftKneeX,
                    ankleY
                ),
                point(
                    PoseLandmark.RIGHT_ANKLE,
                    rightKneeX,
                    ankleY
                )
            )

        return PoseFrameFixture.frame(
            timestampMs = timestampMs,
            points =
                points.associateBy {
                    it.landmark
                },
            sourceWidth = 1000,
            sourceHeight = 1000
        )
    }

    private fun kneeAngle(
        frame: PoseFrame,
        side: SquatSide
    ): Double {

        val hipLandmark =
            when (side) {
                SquatSide.LEFT ->
                    PoseLandmark.LEFT_HIP

                SquatSide.RIGHT ->
                    PoseLandmark.RIGHT_HIP
            }

        val kneeLandmark =
            when (side) {
                SquatSide.LEFT ->
                    PoseLandmark.LEFT_KNEE

                SquatSide.RIGHT ->
                    PoseLandmark.RIGHT_KNEE
            }

        val ankleLandmark =
            when (side) {
                SquatSide.LEFT ->
                    PoseLandmark.LEFT_ANKLE

                SquatSide.RIGHT ->
                    PoseLandmark.RIGHT_ANKLE
            }

        return AngleCalculator.calculateAngle(
            frame.points.getValue(
                hipLandmark
            ),
            frame.points.getValue(
                kneeLandmark
            ),
            frame.points.getValue(
                ankleLandmark
            ),
            frame.sourceWidth,
            frame.sourceHeight
        )
    }

    private fun frameForKneeAngles(
        timestampMs: Long,
        leftKneeAngleDeg: Double,
        rightKneeAngleDeg: Double
    ): PoseFrame {

        val thighLength = 0.15

        val leftRadians =
            Math.toRadians(
                leftKneeAngleDeg
            )

        val rightRadians =
            Math.toRadians(
                rightKneeAngleDeg
            )

        val leftHipDx =
            (sin(leftRadians) * thighLength)
                .toFloat()

        val leftHipDy =
            (cos(leftRadians) * thighLength)
                .toFloat()

        val rightHipDx =
            (sin(rightRadians) * thighLength)
                .toFloat()

        val rightHipDy =
            (cos(rightRadians) * thighLength)
                .toFloat()

        val leftKneeX = 0.35f
        val rightKneeX = 0.65f

        val kneeY = 0.55f
        val ankleY = 0.75f

        val leftHipX =
            leftKneeX + leftHipDx

        val rightHipX =
            rightKneeX - rightHipDx

        val leftHipY =
            kneeY + leftHipDy

        val rightHipY =
            kneeY + rightHipDy

        val points =
            listOf(
                point(
                    PoseLandmark.LEFT_SHOULDER,
                    leftHipX,
                    leftHipY - 0.15f
                ),
                point(
                    PoseLandmark.RIGHT_SHOULDER,
                    rightHipX,
                    rightHipY - 0.15f
                ),
                point(
                    PoseLandmark.LEFT_HIP,
                    leftHipX,
                    leftHipY
                ),
                point(
                    PoseLandmark.RIGHT_HIP,
                    rightHipX,
                    rightHipY
                ),
                point(
                    PoseLandmark.LEFT_KNEE,
                    leftKneeX,
                    kneeY
                ),
                point(
                    PoseLandmark.RIGHT_KNEE,
                    rightKneeX,
                    kneeY
                ),
                point(
                    PoseLandmark.LEFT_ANKLE,
                    leftKneeX,
                    ankleY
                ),
                point(
                    PoseLandmark.RIGHT_ANKLE,
                    rightKneeX,
                    ankleY
                )
            )

        return PoseFrameFixture.frame(
            timestampMs = timestampMs,
            points =
                points.associateBy {
                    it.landmark
                },
            sourceWidth = 1000,
            sourceHeight = 1000
        )
    }

    private fun frameWithTrunkInclination(
        timestampMs: Long,
        trunkInclinationDeg: Double
    ): PoseFrame {

        val baseFrame =
            frameForKneeAngles(
                timestampMs = timestampMs,
                leftKneeAngleDeg = 90.0,
                rightKneeAngleDeg = 90.0
            )

        val radians =
            Math.toRadians(
                trunkInclinationDeg
            )

        val torsoLength = 0.15

        val dx =
            (sin(radians) * torsoLength)
                .toFloat()

        val dy =
            (cos(radians) * torsoLength)
                .toFloat()

        val leftHip =
            baseFrame.points.getValue(
                PoseLandmark.LEFT_HIP
            )

        val rightHip =
            baseFrame.points.getValue(
                PoseLandmark.RIGHT_HIP
            )

        val leftShoulder =
            baseFrame.points.getValue(
                PoseLandmark.LEFT_SHOULDER
            ).copy(
                x = leftHip.x + dx,
                y = leftHip.y - dy
            )

        val rightShoulder =
            baseFrame.points.getValue(
                PoseLandmark.RIGHT_SHOULDER
            ).copy(
                x = rightHip.x + dx,
                y = rightHip.y - dy
            )

        return baseFrame.copy(
            points =
                baseFrame.points +
                        mapOf(
                            PoseLandmark.LEFT_SHOULDER to
                                    leftShoulder,
                            PoseLandmark.RIGHT_SHOULDER to
                                    rightShoulder
                        )
        )
    }

    private fun frameWithSideConfidence(
        timestampMs: Long,
        posture: Posture,
        leftConfidence: Float,
        rightConfidence: Float
    ): PoseFrame {

        val baseFrame =
            frame(
                timestampMs = timestampMs,
                posture = posture
            )

        val leftLandmarks =
            setOf(
                PoseLandmark.LEFT_SHOULDER,
                PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_KNEE,
                PoseLandmark.LEFT_ANKLE
            )

        val rightLandmarks =
            setOf(
                PoseLandmark.RIGHT_SHOULDER,
                PoseLandmark.RIGHT_HIP,
                PoseLandmark.RIGHT_KNEE,
                PoseLandmark.RIGHT_ANKLE
            )

        val updatedPoints =
            baseFrame.points.mapValues { (landmark, point) ->

                when (landmark) {

                    in leftLandmarks ->
                        point.copy(
                            visibility = leftConfidence,
                            presence = leftConfidence
                        )

                    in rightLandmarks ->
                        point.copy(
                            visibility = rightConfidence,
                            presence = rightConfidence
                        )

                    else ->
                        point
                }
            }

        return baseFrame.copy(
            points = updatedPoints
        )
    }
}