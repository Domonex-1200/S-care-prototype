package com.scare.app.analysis.plank

import com.scare.app.analysis.common.AngleCalculator
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.ExerciseAnalyzer
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

class PlankAnalyzer(
    private val poseQualityThresholds: PoseQualityThresholds,
    private val thresholds: PlankThresholds = PlankThresholds.INITIAL
) : ExerciseAnalyzer {

    override val exerciseType: ExerciseType = ExerciseType.PLANK

    private var currentPhase: PlankPhase = PlankPhase.READY
    private var accumulatedHoldDurationMs: Long = 0
    private var lastValidTimestampMs: Long? = null
    private var selectedSide: PlankSide? = null

    override fun analyze(frame: PoseFrame): FrameAnalysisResult = analyze(frame, null)

    internal fun analyze(frame: PoseFrame, measure: ((PoseAngleSample) -> Unit)?): FrameAnalysisResult {
        if (frame.points.isEmpty()) {
            return trackingFailureResult(frame, PoseTrackingStatus.NO_POSE)
        }

        val side = selectedSide?.takeUnless {
            thresholds.maxInclinationFromHorizontalDeg != null && PoseQualityEvaluator.evaluate(
                frame, PlankPoseRequirements.forSide(it), poseQualityThresholds
            ) != PoseTrackingStatus.TRACKING
        } ?: selectInitialSide(frame)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)

        val trackingStatus = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = PlankPoseRequirements.forSide(side),
            thresholds = poseQualityThresholds
        )
        if (trackingStatus != PoseTrackingStatus.TRACKING) {
            return trackingFailureResult(frame, trackingStatus)
        }

        val metrics = calculateMetrics(frame, side)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)

        measure?.invoke(PoseAngleSample(frame.timestampMs, mapOf(
            PoseAngle.ELBOW to metrics.elbowAngle,
            PoseAngle.BODY_ALIGNMENT to metrics.bodyAngle,
            PoseAngle.KNEE to metrics.kneeAngle
        ), MeasuredSide.valueOf(side.name)))

        val feedback = evaluateFeedback(metrics).toMutableList()
        if (thresholds.maxInclinationFromHorizontalDeg != null && hasClearlyBentOtherKnee(frame, side) &&
            feedback.none { it.code == PlankFeedbackCode.KNEE_BENT && it.severity == FeedbackSeverity.ERROR }
        ) {
            feedback += feedback(PlankFeedbackCode.KNEE_BENT, FeedbackSeverity.ERROR, BodyPart.KNEE)
        }
        if (feedback.any { it.severity == FeedbackSeverity.ERROR }) {
            pauseHold()
            return successResult(frame, PlankPhase.READY, feedback)
        }

        selectedSide = side
        accumulateHold(frame.timestampMs)
        currentPhase = PlankPhase.HOLDING
        return successResult(frame, currentPhase, feedback)
    }

    override fun reset() {
        accumulatedHoldDurationMs = 0
        resetTracking()
    }

    internal fun resetTracking() {
        pauseHold()
        selectedSide = null
    }

    private fun hasClearlyBentOtherKnee(frame: PoseFrame, side: PlankSide): Boolean {
        val joints = if (side == PlankSide.LEFT)
            listOf(PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
        else listOf(PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
        if (PoseQualityEvaluator.evaluate(frame, joints.toSet(), poseQualityThresholds) != PoseTrackingStatus.TRACKING)
            return false
        val (hip, knee, ankle) = joints.map(frame.points::getValue)
        val angle = AngleCalculator.calculateAngle(hip, knee, ankle, frame.sourceWidth, frame.sourceHeight)
        return angle.isFinite() && angle < CLEARLY_BENT_KNEE_DEG
    }

    private fun selectInitialSide(frame: PoseFrame): PlankSide? {
        val leftTracking = PoseQualityEvaluator.evaluate(
            frame,
            PlankPoseRequirements.leftSide,
            poseQualityThresholds
        ) == PoseTrackingStatus.TRACKING
        val rightTracking = PoseQualityEvaluator.evaluate(
            frame,
            PlankPoseRequirements.rightSide,
            poseQualityThresholds
        ) == PoseTrackingStatus.TRACKING

        return when {
            leftTracking && !rightTracking -> PlankSide.LEFT
            rightTracking && !leftTracking -> PlankSide.RIGHT
            leftTracking && rightTracking -> {
                if (thresholds.maxInclinationFromHorizontalDeg != null) {
                    val validSides = PlankSide.entries.filter { side ->
                        calculateMetrics(frame, side)?.let { metrics ->
                            evaluateFeedback(metrics).none { it.severity == FeedbackSeverity.ERROR }
                        } == true
                    }
                    if (validSides.size == 1) return validSides.single()
                }
                if (sideConfidenceScore(frame, PlankSide.RIGHT) > sideConfidenceScore(frame, PlankSide.LEFT)) {
                    PlankSide.RIGHT
                } else {
                    PlankSide.LEFT
                }
            }

            else -> null
        }
    }

    private fun sideConfidenceScore(frame: PoseFrame, side: PlankSide): Double {
        val values = PlankPoseRequirements.forSide(side).flatMap { landmark ->
            val point = frame.points[landmark] ?: return@flatMap emptyList()
            buildList {
                point.visibility?.takeIf { it.isFinite() }?.let { add(it.toDouble()) }
                point.presence?.takeIf { it.isFinite() }?.let { add(it.toDouble()) }
            }
        }
        return values.average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun calculateMetrics(frame: PoseFrame, side: PlankSide): PlankMetrics? {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) {
            return null
        }

        val points = pointsFor(frame, side) ?: return null
        if (listOf(points.shoulder, points.elbow, points.wrist, points.hip, points.knee, points.ankle)
                .any { !it.x.isFinite() || !it.y.isFinite() }
        ) {
            return null
        }

        val elbowAngle = AngleCalculator.calculateAngle(
            points.shoulder, points.elbow, points.wrist, frame.sourceWidth, frame.sourceHeight
        )
        val bodyAngle = AngleCalculator.calculateAngle(
            points.shoulder, points.hip, points.ankle, frame.sourceWidth, frame.sourceHeight
        )
        val kneeAngle = AngleCalculator.calculateAngle(
            points.hip, points.knee, points.ankle, frame.sourceWidth, frame.sourceHeight
        )

        val shoulderHipDx = ((points.shoulder.x - points.hip.x) * frame.sourceWidth).toDouble()
        val shoulderHipDy = ((points.shoulder.y - points.hip.y) * frame.sourceHeight).toDouble()
        val torsoLength = sqrt(shoulderHipDx * shoulderHipDx + shoulderHipDy * shoulderHipDy)
        val shoulderElbowOffset = abs(
            ((points.shoulder.x - points.elbow.x) * frame.sourceWidth).toDouble()
        ) / torsoLength

        if (!elbowAngle.isFinite() || !bodyAngle.isFinite() || !kneeAngle.isFinite() ||
            !torsoLength.isFinite() || torsoLength == 0.0 || !shoulderElbowOffset.isFinite()
        ) {
            return null
        }

        val dx = (points.shoulder.x - points.ankle.x).toDouble() * frame.sourceWidth
        val dy = (points.shoulder.y - points.ankle.y).toDouble() * frame.sourceHeight
        val inclination = Math.toDegrees(atan2(abs(dy), abs(dx)))
        return PlankMetrics(elbowAngle, shoulderElbowOffset, bodyAngle, kneeAngle, inclination)
    }

    private fun evaluateFeedback(metrics: PlankMetrics): List<PostureFeedback> {
        val feedback = mutableListOf<PostureFeedback>()

        val maxInclination = thresholds.maxInclinationFromHorizontalDeg
        if (maxInclination != null && metrics.inclination > maxInclination) {
            feedback += feedback(PlankFeedbackCode.POSITION_NOT_HORIZONTAL, FeedbackSeverity.ERROR, BodyPart.TORSO)
        }

        if (metrics.elbowAngle < thresholds.elbowMinDeg - ANGLE_EPSILON_DEG ||
            metrics.elbowAngle > thresholds.elbowMaxDeg + ANGLE_EPSILON_DEG
        ) {
            feedback += feedback(PlankFeedbackCode.ELBOW_ANGLE, FeedbackSeverity.ERROR, BodyPart.ELBOW)
        }

        when {
            metrics.shoulderElbowOffset > thresholds.shoulderElbowWarningMaxOffset + OFFSET_EPSILON ->
                feedback += feedback(PlankFeedbackCode.ELBOW_ALIGNMENT, FeedbackSeverity.ERROR, BodyPart.SHOULDER)

            metrics.shoulderElbowOffset > thresholds.shoulderElbowGoodMaxOffset + OFFSET_EPSILON ->
                feedback += feedback(PlankFeedbackCode.ELBOW_ALIGNMENT, FeedbackSeverity.WARNING, BodyPart.SHOULDER)
        }

        when {
            metrics.bodyAngle < thresholds.bodyWarningMinDeg - ANGLE_EPSILON_DEG ->
                feedback += feedback(PlankFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.ERROR, BodyPart.HIP)

            metrics.bodyAngle < thresholds.bodyGoodMinDeg - ANGLE_EPSILON_DEG ->
                feedback += feedback(PlankFeedbackCode.BODY_MISALIGNMENT, FeedbackSeverity.WARNING, BodyPart.HIP)
        }

        when {
            metrics.kneeAngle < thresholds.kneeWarningMinDeg - ANGLE_EPSILON_DEG ->
                feedback += feedback(PlankFeedbackCode.KNEE_BENT, FeedbackSeverity.ERROR, BodyPart.KNEE)

            metrics.kneeAngle < thresholds.kneeGoodMinDeg - ANGLE_EPSILON_DEG ->
                feedback += feedback(PlankFeedbackCode.KNEE_BENT, FeedbackSeverity.WARNING, BodyPart.KNEE)
        }

        return feedback
    }

    private fun accumulateHold(timestampMs: Long) {
        val previousTimestamp = lastValidTimestampMs
        if (previousTimestamp == null) {
            lastValidTimestampMs = timestampMs
            return
        }

        if (timestampMs > previousTimestamp) {
            accumulatedHoldDurationMs += timestampMs - previousTimestamp
            lastValidTimestampMs = timestampMs
        }
    }

    private fun pauseHold() {
        currentPhase = PlankPhase.READY
        lastValidTimestampMs = null
    }

    private fun pointsFor(frame: PoseFrame, side: PlankSide): PlankPoints? {
        val landmarks = when (side) {
            PlankSide.LEFT -> listOf(
                PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST,
                PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE
            )

            PlankSide.RIGHT -> listOf(
                PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST,
                PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE
            )
        }
        return PlankPoints(
            shoulder = frame.points[landmarks[0]] ?: return null,
            elbow = frame.points[landmarks[1]] ?: return null,
            wrist = frame.points[landmarks[2]] ?: return null,
            hip = frame.points[landmarks[3]] ?: return null,
            knee = frame.points[landmarks[4]] ?: return null,
            ankle = frame.points[landmarks[5]] ?: return null
        )
    }

    private fun feedback(code: PlankFeedbackCode, severity: FeedbackSeverity, target: BodyPart) =
        PostureFeedback(code, severity, target)

    private fun successResult(
        frame: PoseFrame,
        phase: PlankPhase,
        feedback: List<PostureFeedback>
    ) = FrameAnalysisResult(
        exerciseType = exerciseType,
        timestampMs = frame.timestampMs,
        trackingStatus = PoseTrackingStatus.TRACKING,
        phase = phase,
        repetitionCount = null,
        holdDurationMs = accumulatedHoldDurationMs,
        feedback = feedback
    )

    private fun trackingFailureResult(frame: PoseFrame, trackingStatus: PoseTrackingStatus): FrameAnalysisResult {
        pauseHold()
        return FrameAnalysisResult(
            exerciseType = exerciseType,
            timestampMs = frame.timestampMs,
            trackingStatus = trackingStatus,
            phase = null,
            repetitionCount = null,
            holdDurationMs = accumulatedHoldDurationMs,
            feedback = emptyList()
        )
    }

    private data class PlankPoints(
        val shoulder: PosePoint,
        val elbow: PosePoint,
        val wrist: PosePoint,
        val hip: PosePoint,
        val knee: PosePoint,
        val ankle: PosePoint
    )

    private data class PlankMetrics(
        val elbowAngle: Double,
        val shoulderElbowOffset: Double,
        val bodyAngle: Double,
        val kneeAngle: Double,
        val inclination: Double
    )

    private companion object {
        const val CLEARLY_BENT_KNEE_DEG = 125.0
        const val ANGLE_EPSILON_DEG = 1e-4
        const val OFFSET_EPSILON = 1e-6
    }
}
