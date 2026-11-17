package com.scare.app.analysis.lunge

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

class LungeAnalyzer(
    private val poseQualityThresholds: PoseQualityThresholds,
    private val thresholds: LungeThresholds = LungeThresholds.INITIAL
) : ExerciseAnalyzer {

    override val exerciseType = ExerciseType.LUNGE

    private var currentPhase = LungePhase.TOP
    private var repetitionCount = 0
    private var isReadyForRepetition = false
    private var selectedFrontLeg: LungeLeg? = null

    override fun analyze(frame: PoseFrame): FrameAnalysisResult = analyze(frame, null)

    internal fun analyze(frame: PoseFrame, measure: ((PoseAngleSample) -> Unit)?): FrameAnalysisResult {
        if (frame.points.isEmpty()) {
            return trackingFailureResult(frame, PoseTrackingStatus.NO_POSE)
        }

        val trackingStatus = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = LungePoseRequirements.requiredLandmarks,
            thresholds = poseQualityThresholds
        )

        if (trackingStatus != PoseTrackingStatus.TRACKING) {
            return trackingFailureResult(frame, trackingStatus)
        }

        val baseAngles = calculateBaseAngles(frame)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)

        fun emitAngles(leg: LungeLeg? = null, movement: LungeMovementAngles? = null) {
            measure?.invoke(PoseAngleSample(frame.timestampMs, buildMap {
                put(PoseAngle.LEFT_KNEE, baseAngles.leftKneeAngle)
                put(PoseAngle.RIGHT_KNEE, baseAngles.rightKneeAngle)
                if (movement != null) {
                    put(PoseAngle.HIP, movement.frontHipAngle)
                    put(PoseAngle.TRUNK_INCLINATION, movement.trunkInclinationDeg)
                }
            }, leg?.let { MeasuredSide.valueOf(it.name) }, when (leg) {
                LungeLeg.LEFT -> PoseAngle.LEFT_KNEE
                LungeLeg.RIGHT -> PoseAngle.RIGHT_KNEE
                null -> null
            }))
        }

        if (!isReadyForRepetition) {
            emitAngles()
            if (isTop(baseAngles)) {
                isReadyForRepetition = true
                currentPhase = LungePhase.TOP
            }

            return successResult(
                frame = frame,
                phase = if (isReadyForRepetition) currentPhase else null
            )
        }

        val previousPhase = currentPhase
        val frontLeg = selectedFrontLeg

        if (currentPhase == LungePhase.TOP && frontLeg == null) {
            val candidate = detectFrontLeg(frame)
            if (candidate != null && kneeAngleFor(candidate, baseAngles) < thresholds.kneeTopMinDeg - ANGLE_EPSILON_DEG) {
                selectedFrontLeg = candidate
                currentPhase = LungePhase.DESCENDING
            }
        } else if (frontLeg != null) {
            val movementAngles = calculateMovementAngles(frame, frontLeg, baseAngles)
                ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)
            emitAngles(frontLeg, movementAngles)
            updatePhase(movementAngles)

            val feedback = evaluateFeedback(previousPhase, currentPhase, movementAngles)
            val result = successResult(frame, currentPhase, feedback)

            if (currentPhase == LungePhase.TOP && previousPhase != LungePhase.TOP) {
                selectedFrontLeg = null
            }

            return result
        }

        emitAngles(selectedFrontLeg)
        return successResult(frame, currentPhase)
    }

    override fun reset() {
        currentPhase = LungePhase.TOP
        repetitionCount = 0
        isReadyForRepetition = false
        selectedFrontLeg = null
    }

    private fun updatePhase(angles: LungeMovementAngles) {
        when (currentPhase) {
            LungePhase.TOP -> Unit

            LungePhase.DESCENDING -> when {
                angles.frontKneeAngle <= thresholds.frontKneeBottomMaxDeg + ANGLE_EPSILON_DEG ->
                    currentPhase = LungePhase.BOTTOM

                isTop(angles.base) ->
                    currentPhase = LungePhase.TOP
            }

            LungePhase.BOTTOM -> {
                if (angles.frontKneeAngle > thresholds.frontKneeBottomMaxDeg + ANGLE_EPSILON_DEG) {
                    currentPhase = LungePhase.ASCENDING
                }
            }

            LungePhase.ASCENDING -> when {
                isTop(angles.base) -> {
                    repetitionCount += 1
                    currentPhase = LungePhase.TOP
                }

                angles.frontKneeAngle <= thresholds.frontKneeBottomMaxDeg + ANGLE_EPSILON_DEG ->
                    currentPhase = LungePhase.BOTTOM
            }
        }
    }

    private fun evaluateFeedback(
        previousPhase: LungePhase,
        currentPhase: LungePhase,
        angles: LungeMovementAngles
    ): List<PostureFeedback> {
        val feedback = mutableListOf<PostureFeedback>()

        if (previousPhase == LungePhase.DESCENDING && currentPhase == LungePhase.TOP) {
            feedback += PostureFeedback(
                code = LungeFeedbackCode.INSUFFICIENT_DEPTH,
                severity = FeedbackSeverity.WARNING,
                target = BodyPart.KNEE
            )
        }

        if (currentPhase == LungePhase.BOTTOM) {
            val severity = when {
                angles.trunkInclinationDeg > thresholds.trunkWarningMaxInclinationDeg + ANGLE_EPSILON_DEG ->
                    FeedbackSeverity.ERROR

                angles.trunkInclinationDeg > thresholds.trunkGoodMaxInclinationDeg + ANGLE_EPSILON_DEG ->
                    FeedbackSeverity.WARNING

                else -> null
            }

            if (severity != null) {
                feedback += PostureFeedback(
                    code = LungeFeedbackCode.EXCESSIVE_FORWARD_LEAN,
                    severity = severity,
                    target = BodyPart.TORSO
                )
            }
        }

        return feedback
    }

    private fun detectFrontLeg(frame: PoseFrame): LungeLeg? {
        if (frame.points[PoseLandmark.LEFT_ANKLE]?.x == frame.points[PoseLandmark.RIGHT_ANKLE]?.x) return null
        // Hip flexion distinguishes the stepping leg without assuming a screen-facing direction.
        val base = calculateBaseAngles(frame) ?: return null
        val left = calculateMovementAngles(frame, LungeLeg.LEFT, base)?.frontHipAngle ?: return null
        val right = calculateMovementAngles(frame, LungeLeg.RIGHT, base)?.frontHipAngle ?: return null
        return when {
            left < right - ANGLE_EPSILON_DEG -> LungeLeg.LEFT
            right < left - ANGLE_EPSILON_DEG -> LungeLeg.RIGHT
            else -> null // Ambiguous geometry must not invent a front leg.
        }
    }

    private fun calculateBaseAngles(frame: PoseFrame): LungeBaseAngles? {
        val leftKnee = calculateKneeAngle(frame, LungeLeg.LEFT) ?: return null
        val rightKnee = calculateKneeAngle(frame, LungeLeg.RIGHT) ?: return null
        return LungeBaseAngles(leftKnee, rightKnee)
    }

    private fun calculateMovementAngles(
        frame: PoseFrame,
        frontLeg: LungeLeg,
        base: LungeBaseAngles
    ): LungeMovementAngles? {
        val points = pointsFor(frontLeg, frame) ?: return null
        val frontHipAngle = AngleCalculator.calculateAngle(
            points.shoulder,
            points.hip,
            points.knee,
            frame.sourceWidth,
            frame.sourceHeight
        )
        val trunkInclination = calculateInclinationFromVertical(
            start = points.shoulder,
            end = points.hip,
            frame = frame,
            facingDirection = if (points.ankle.x > (frame.points[if (frontLeg == LungeLeg.LEFT)
                    PoseLandmark.RIGHT_ANKLE else PoseLandmark.LEFT_ANKLE]?.x ?: points.ankle.x)) 1.0 else -1.0
        )

        if (!frontHipAngle.isFinite() || !trunkInclination.isFinite()) {
            return null
        }

        return LungeMovementAngles(
            base = base,
            frontKneeAngle = kneeAngleFor(frontLeg, base),
            frontHipAngle = frontHipAngle,
            trunkInclinationDeg = trunkInclination
        )
    }

    private fun calculateKneeAngle(frame: PoseFrame, leg: LungeLeg): Double? {
        val points = pointsFor(leg, frame) ?: return null
        val angle = AngleCalculator.calculateAngle(
            points.hip,
            points.knee,
            points.ankle,
            frame.sourceWidth,
            frame.sourceHeight
        )
        return angle.takeIf { it.isFinite() }
    }

    private fun pointsFor(leg: LungeLeg, frame: PoseFrame): LungeLegPoints? {
        val landmarks = when (leg) {
            LungeLeg.LEFT -> Triple(
                PoseLandmark.LEFT_SHOULDER,
                PoseLandmark.LEFT_HIP,
                PoseLandmark.LEFT_KNEE
            ) to PoseLandmark.LEFT_ANKLE

            LungeLeg.RIGHT -> Triple(
                PoseLandmark.RIGHT_SHOULDER,
                PoseLandmark.RIGHT_HIP,
                PoseLandmark.RIGHT_KNEE
            ) to PoseLandmark.RIGHT_ANKLE
        }

        val (upper, ankleLandmark) = landmarks
        return LungeLegPoints(
            shoulder = frame.points[upper.first] ?: return null,
            hip = frame.points[upper.second] ?: return null,
            knee = frame.points[upper.third] ?: return null,
            ankle = frame.points[ankleLandmark] ?: return null
        )
    }

    private fun calculateInclinationFromVertical(
        start: PosePoint,
        end: PosePoint,
        frame: PoseFrame,
        facingDirection: Double
    ): Double {
        val dx = ((start.x - end.x) * frame.sourceWidth).toDouble()
        val dy = ((start.y - end.y) * frame.sourceHeight).toDouble()

        if (dx == 0.0 && dy == 0.0) {
            return Double.NaN
        }

        val magnitude = Math.toDegrees(atan2(abs(dx), abs(dy)))
        return if (dx * facingDirection >= 0) magnitude else -magnitude
    }

    private fun isTop(angles: LungeBaseAngles) =
        angles.leftKneeAngle >= thresholds.kneeTopMinDeg - ANGLE_EPSILON_DEG &&
                angles.rightKneeAngle >= thresholds.kneeTopMinDeg - ANGLE_EPSILON_DEG

    private fun kneeAngleFor(leg: LungeLeg, angles: LungeBaseAngles) =
        when (leg) {
            LungeLeg.LEFT -> angles.leftKneeAngle
            LungeLeg.RIGHT -> angles.rightKneeAngle
        }

    private fun successResult(
        frame: PoseFrame,
        phase: LungePhase?,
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

    private data class LungeLegPoints(
        val shoulder: PosePoint,
        val hip: PosePoint,
        val knee: PosePoint,
        val ankle: PosePoint
    )

    private data class LungeBaseAngles(
        val leftKneeAngle: Double,
        val rightKneeAngle: Double
    )

    private data class LungeMovementAngles(
        val base: LungeBaseAngles,
        val frontKneeAngle: Double,
        val frontHipAngle: Double,
        val trunkInclinationDeg: Double
    )

    private companion object {
        const val ANGLE_EPSILON_DEG = 1e-4
    }
}
