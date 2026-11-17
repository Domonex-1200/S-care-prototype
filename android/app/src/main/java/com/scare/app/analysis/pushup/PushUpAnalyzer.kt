package com.scare.app.analysis.pushup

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

class PushUpAnalyzer(
    private val poseQualityThresholds: PoseQualityThresholds,
    private val thresholds: PushUpThresholds = PushUpThresholds.INITIAL
) : ExerciseAnalyzer {

    override val exerciseType: ExerciseType = ExerciseType.PUSH_UP

    private var currentPhase: PushUpPhase = PushUpPhase.TOP
    private var repetitionCount: Int = 0
    private var isReadyForRepetition: Boolean = false
    private var selectedSide: PushUpSide? = null

    override fun analyze(frame: PoseFrame): FrameAnalysisResult = analyze(frame, null)

    internal fun analyze(frame: PoseFrame, measure: ((PoseAngleSample) -> Unit)?): FrameAnalysisResult {
        if (frame.points.isEmpty()) {
            return trackingFailureResult(frame, PoseTrackingStatus.NO_POSE)
        }

        val side = selectedSide ?: selectInitialSide(frame)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)

        val trackingStatus = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = PushUpPoseRequirements.forSide(side),
            thresholds = poseQualityThresholds
        )
        if (trackingStatus != PoseTrackingStatus.TRACKING) {
            return trackingFailureResult(frame, trackingStatus)
        }

        val angles = calculateAngles(frame, side)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)

        measure?.invoke(PoseAngleSample(frame.timestampMs, mapOf(
            PoseAngle.ELBOW to angles.elbowAngle,
            PoseAngle.BODY_ALIGNMENT to angles.bodyAngle
        ), MeasuredSide.valueOf(side.name), PoseAngle.ELBOW))

        if (selectedSide == null) {
            selectedSide = side
        }

        if (!isReadyForRepetition) {
            if (angles.elbowAngle >= thresholds.elbowTopMinDeg - ANGLE_EPSILON_DEG) {
                isReadyForRepetition = true
                currentPhase = PushUpPhase.TOP
            }

            return successResult(
                frame = frame,
                phase = if (isReadyForRepetition) currentPhase else null
            )
        }

        val previousPhase = currentPhase
        updatePhase(angles.elbowAngle)

        return successResult(
            frame = frame,
            phase = currentPhase,
            feedback = evaluateFeedback(previousPhase, currentPhase, angles)
        )
    }

    override fun reset() {
        currentPhase = PushUpPhase.TOP
        repetitionCount = 0
        isReadyForRepetition = false
        selectedSide = null
    }

    private fun selectInitialSide(frame: PoseFrame): PushUpSide? {
        val leftTracking = PoseQualityEvaluator.evaluate(
            frame,
            PushUpPoseRequirements.leftSide,
            poseQualityThresholds
        ) == PoseTrackingStatus.TRACKING
        val rightTracking = PoseQualityEvaluator.evaluate(
            frame,
            PushUpPoseRequirements.rightSide,
            poseQualityThresholds
        ) == PoseTrackingStatus.TRACKING

        return when {
            leftTracking && !rightTracking -> PushUpSide.LEFT
            rightTracking && !leftTracking -> PushUpSide.RIGHT
            leftTracking && rightTracking -> {
                if (sideConfidenceScore(frame, PushUpSide.RIGHT) > sideConfidenceScore(frame, PushUpSide.LEFT)) {
                    PushUpSide.RIGHT
                } else {
                    PushUpSide.LEFT
                }
            }

            else -> null
        }
    }

    private fun sideConfidenceScore(frame: PoseFrame, side: PushUpSide): Double {
        val values = PushUpPoseRequirements.forSide(side).flatMap { landmark ->
            val point = frame.points[landmark] ?: return@flatMap emptyList()
            buildList {
                point.visibility?.takeIf { it.isFinite() }?.let { add(it.toDouble()) }
                point.presence?.takeIf { it.isFinite() }?.let { add(it.toDouble()) }
            }
        }

        return values.average().takeIf { it.isFinite() } ?: 0.0
    }

    private fun calculateAngles(frame: PoseFrame, side: PushUpSide): PushUpAngles? {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) {
            return null
        }

        val points = pointsFor(frame, side) ?: return null
        if (listOf(points.shoulder, points.elbow, points.wrist, points.hip, points.ankle)
                .any { !it.x.isFinite() || !it.y.isFinite() }
        ) {
            return null
        }

        val elbowAngle = AngleCalculator.calculateAngle(
            points.shoulder,
            points.elbow,
            points.wrist,
            frame.sourceWidth,
            frame.sourceHeight
        )
        val bodyAngle = AngleCalculator.calculateAngle(
            points.shoulder,
            points.hip,
            points.ankle,
            frame.sourceWidth,
            frame.sourceHeight
        )

        if (!elbowAngle.isFinite() || !bodyAngle.isFinite()) {
            return null
        }

        return PushUpAngles(elbowAngle, bodyAngle)
    }

    private fun updatePhase(elbowAngle: Double) {
        when (currentPhase) {
            PushUpPhase.TOP -> {
                if (elbowAngle < thresholds.elbowTopMinDeg - ANGLE_EPSILON_DEG) {
                    currentPhase = PushUpPhase.DESCENDING
                }
            }

            PushUpPhase.DESCENDING -> when {
                elbowAngle <= thresholds.elbowBottomMaxDeg + ANGLE_EPSILON_DEG -> currentPhase = PushUpPhase.BOTTOM
                elbowAngle >= thresholds.elbowTopMinDeg - ANGLE_EPSILON_DEG -> currentPhase = PushUpPhase.TOP
            }

            PushUpPhase.BOTTOM -> {
                if (elbowAngle > thresholds.elbowBottomMaxDeg + ANGLE_EPSILON_DEG) {
                    currentPhase = PushUpPhase.ASCENDING
                }
            }

            PushUpPhase.ASCENDING -> when {
                elbowAngle >= thresholds.elbowTopMinDeg - ANGLE_EPSILON_DEG -> {
                    repetitionCount += 1
                    currentPhase = PushUpPhase.TOP
                }

                elbowAngle <= thresholds.elbowBottomMaxDeg + ANGLE_EPSILON_DEG -> currentPhase = PushUpPhase.BOTTOM
            }
        }
    }

    private fun evaluateFeedback(
        previousPhase: PushUpPhase,
        phase: PushUpPhase,
        angles: PushUpAngles
    ): List<PostureFeedback> {
        val feedback = mutableListOf<PostureFeedback>()

        if (previousPhase == PushUpPhase.DESCENDING && phase == PushUpPhase.TOP) {
            feedback += PostureFeedback(
                code = PushUpFeedbackCode.INSUFFICIENT_DEPTH,
                severity = FeedbackSeverity.WARNING,
                target = BodyPart.ELBOW
            )
        }

        if (phase == PushUpPhase.BOTTOM) {
            val severity = when {
                angles.bodyAngle < thresholds.bodyWarningMinDeg -> FeedbackSeverity.ERROR
                angles.bodyAngle < thresholds.bodyGoodMinDeg -> FeedbackSeverity.WARNING
                else -> null
            }
            if (severity != null) {
                feedback += PostureFeedback(
                    code = PushUpFeedbackCode.BODY_MISALIGNMENT,
                    severity = severity,
                    target = BodyPart.HIP
                )
            }
        }

        return feedback
    }

    private fun pointsFor(frame: PoseFrame, side: PushUpSide): PushUpPoints? {
        val landmarks = when (side) {
            PushUpSide.LEFT -> listOf(
                PoseLandmark.LEFT_SHOULDER,
                PoseLandmark.LEFT_ELBOW,
                PoseLandmark.LEFT_WRIST,
                PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_ANKLE
            )

            PushUpSide.RIGHT -> listOf(
                PoseLandmark.RIGHT_SHOULDER,
                PoseLandmark.RIGHT_ELBOW,
                PoseLandmark.RIGHT_WRIST,
                PoseLandmark.RIGHT_HIP,
                PoseLandmark.RIGHT_ANKLE
            )
        }

        return PushUpPoints(
            shoulder = frame.points[landmarks[0]] ?: return null,
            elbow = frame.points[landmarks[1]] ?: return null,
            wrist = frame.points[landmarks[2]] ?: return null,
            hip = frame.points[landmarks[3]] ?: return null,
            ankle = frame.points[landmarks[4]] ?: return null
        )
    }

    private fun successResult(
        frame: PoseFrame,
        phase: PushUpPhase?,
        feedback: List<PostureFeedback> = emptyList()
    ) = FrameAnalysisResult(
        exerciseType = exerciseType,
        timestampMs = frame.timestampMs,
        trackingStatus = PoseTrackingStatus.TRACKING,
        phase = phase,
        repetitionCount = repetitionCount,
        holdDurationMs = null,
        feedback = feedback
    )

    private fun trackingFailureResult(
        frame: PoseFrame,
        trackingStatus: PoseTrackingStatus
    ) = FrameAnalysisResult(
        exerciseType = exerciseType,
        timestampMs = frame.timestampMs,
        trackingStatus = trackingStatus,
        phase = null,
        repetitionCount = repetitionCount,
        holdDurationMs = null,
        feedback = emptyList()
    )

    private data class PushUpPoints(
        val shoulder: PosePoint,
        val elbow: PosePoint,
        val wrist: PosePoint,
        val hip: PosePoint,
        val ankle: PosePoint
    )

    private data class PushUpAngles(
        val elbowAngle: Double,
        val bodyAngle: Double
    )

    private companion object {
        const val ANGLE_EPSILON_DEG = 1e-4
    }
}
