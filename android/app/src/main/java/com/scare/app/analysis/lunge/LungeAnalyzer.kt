package com.scare.app.analysis.lunge

import com.scare.app.analysis.common.AngleCalculator
import com.scare.app.analysis.common.BodyPart
import com.scare.app.analysis.common.ExerciseAnalyzer
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FeedbackSeverity
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.ImagePoint
import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.MotionObservation
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.analysis.common.RepetitionMotionEvidence
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.analysis.common.inImage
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
    private val leftSupport = thresholds.motion?.let(::RepetitionMotionEvidence)
    private val rightSupport = thresholds.motion?.let(::RepetitionMotionEvidence)
    internal var repetitionRejection: RepetitionRejection? = null
        private set

    override fun analyze(frame: PoseFrame): FrameAnalysisResult = analyze(frame, null)

    internal fun analyze(frame: PoseFrame, measure: ((PoseAngleSample) -> Unit)?): FrameAnalysisResult {
        repetitionRejection = null
        if (frame.points.isEmpty()) {
            return trackingFailureResult(frame, PoseTrackingStatus.NO_POSE)
        }

        val trackingStatus = PoseQualityEvaluator.evaluate(
            frame = frame,
            requiredLandmarks = LungePoseRequirements.requiredLandmarks,
            thresholds = poseQualityThresholds
        )

        if (trackingStatus != PoseTrackingStatus.TRACKING && leftSupport == null) {
            return trackingFailureResult(frame, trackingStatus)
        }

        val baseAngles = calculateBaseAngles(frame)
            ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)
        val support = if (leftSupport != null) measureSupport(frame) else null

        fun emitAngles(leg: LungeLeg? = null, movement: LungeMovementAngles? = null) {
            measure?.invoke(PoseAngleSample(frame.timestampMs, buildMap {
                baseAngles.leftKneeAngle?.let { put(PoseAngle.LEFT_KNEE, it) }
                baseAngles.rightKneeAngle?.let { put(PoseAngle.RIGHT_KNEE, it) }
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
            if (isTop(frame, baseAngles)) {
                isReadyForRepetition = true
                currentPhase = LungePhase.TOP
                support?.let(::startMotion)
            }

            return successResult(
                frame = frame,
                phase = if (isReadyForRepetition) currentPhase else null
            )
        }

        val previousPhase = currentPhase
        val frontLeg = selectedFrontLeg

        if (currentPhase == LungePhase.TOP && frontLeg == null) {
            val candidate = if (isTop(frame, baseAngles)) null else detectFrontLeg(frame, baseAngles)
            if (candidate != null &&
                kneeAngleFor(candidate, baseAngles)?.let { it < thresholds.kneeTopMinDeg - ANGLE_EPSILON_DEG } == true
            ) {
                val angles = calculateMovementAngles(frame, candidate, baseAngles)
                    ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)
                selectedFrontLeg = candidate
                val atDepth = atDepth(angles.frontKneeAngle)
                currentPhase = if (atDepth) LungePhase.BOTTOM else LungePhase.DESCENDING
                support?.let { observeMotion(it, atDepth) }
                emitAngles(candidate, angles)
                return successResult(frame, currentPhase, evaluateFeedback(previousPhase, currentPhase, angles))
            }
        } else if (frontLeg != null) {
            val movementAngles = calculateMovementAngles(frame, frontLeg, baseAngles)
                ?: return trackingFailureResult(frame, PoseTrackingStatus.LOW_CONFIDENCE)
            emitAngles(frontLeg, movementAngles)
            val atDepth = atDepth(movementAngles.frontKneeAngle)
            support?.let { observeMotion(it, atDepth) }
            val completed = updatePhase(atDepth, isTop(frame, baseAngles, frontLeg))
            val feedback = evaluateFeedback(previousPhase, currentPhase, movementAngles).toMutableList()
            if (completed) {
                val supports = listOfNotNull(
                    support?.left?.let { end -> leftSupport?.let { it to end } },
                    support?.right?.let { end -> rightSupport?.let { it to end } }
                )
                val rejections = supports.map { (tracker, end) -> tracker.rejectionAt(end) }
                if (leftSupport == null || rejections.any { it == null }) {
                    repetitionCount++
                } else {
                    // Report the support chain that progressed furthest through validation.
                    repetitionRejection = rejections.filterNotNull().maxOrNull()
                        ?: RepetitionRejection.OBSERVATION_GAP
                    feedback += PostureFeedback(
                        LungeFeedbackCode.MOTION_NOT_VERIFIED, FeedbackSeverity.WARNING, BodyPart.HIP
                    )
                }
            } else if (previousPhase == LungePhase.DESCENDING && currentPhase == LungePhase.TOP) {
                repetitionRejection = RepetitionRejection.DEPTH_OR_BEND
            }

            if (currentPhase == LungePhase.TOP && previousPhase != LungePhase.TOP) {
                selectedFrontLeg = null
                support?.let(::startMotion)
            }

            return successResult(frame, currentPhase, feedback)
        }

        if (isTop(frame, baseAngles)) support?.let(::startMotion)
        emitAngles(selectedFrontLeg)
        return successResult(frame, currentPhase)
    }

    override fun reset() {
        currentPhase = LungePhase.TOP
        repetitionCount = 0
        isReadyForRepetition = false
        selectedFrontLeg = null
        leftSupport?.clear()
        rightSupport?.clear()
    }

    internal fun isReadyPose(frame: PoseFrame): Boolean = calculateBaseAngles(frame)?.let { isTop(frame, it) } == true

    private fun atDepth(frontKneeAngle: Double) =
        frontKneeAngle <= thresholds.frontKneeBottomMaxDeg + thresholds.countingDepthToleranceDeg + ANGLE_EPSILON_DEG

    private fun updatePhase(atDepth: Boolean, atTop: Boolean): Boolean {
        val passedBottom = currentPhase == LungePhase.BOTTOM || currentPhase == LungePhase.ASCENDING
        currentPhase = when {
            atTop -> LungePhase.TOP
            atDepth -> LungePhase.BOTTOM
            passedBottom -> LungePhase.ASCENDING
            else -> LungePhase.DESCENDING
        }
        return passedBottom && atTop
    }

    private fun measureSupport(frame: PoseFrame): SupportObservations {
        val scale = projectedLegScale(frame)
        fun observation(hip: PoseLandmark, ankle: PoseLandmark): MotionObservation? {
            val moving = trackedPoint(frame, hip)?.inImage(frame) ?: return null
            val support = trackedPoint(frame, ankle)?.inImage(frame) ?: return null
            // Each foot keeps its own hip reference across temporary occlusion of the other leg.
            return MotionObservation(frame.timestampMs, moving, support, null, scale)
        }
        return SupportObservations(observation(PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_ANKLE),
            observation(PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_ANKLE))
    }

    private fun projectedLegScale(frame: PoseFrame): Double =
        LungeLeg.entries.mapNotNull { leg ->
            val points = legPoints(frame, leg) ?: return@mapNotNull null
            val knee = points.second.inImage(frame)
            points.first.inImage(frame).distanceTo(knee) + knee.distanceTo(points.third.inImage(frame))
        }.average()

    private fun trackedPoint(frame: PoseFrame, joint: PoseLandmark): PosePoint? =
        frame.points[joint]?.takeIf { PoseQualityEvaluator.usable(it, poseQualityThresholds) }

    private fun legPoints(frame: PoseFrame, leg: LungeLeg): Triple<PosePoint, PosePoint, PosePoint>? {
        val left = leg == LungeLeg.LEFT
        val hip = trackedPoint(frame, if (left) PoseLandmark.LEFT_HIP else PoseLandmark.RIGHT_HIP) ?: return null
        val knee = trackedPoint(frame, if (left) PoseLandmark.LEFT_KNEE else PoseLandmark.RIGHT_KNEE) ?: return null
        val ankle = trackedPoint(frame, if (left) PoseLandmark.LEFT_ANKLE else PoseLandmark.RIGHT_ANKLE) ?: return null
        return Triple(hip, knee, ankle)
    }

    // Either foot can be the fixed reference in a forward or reverse lunge.
    private fun startMotion(support: SupportObservations) {
        support.left?.let { leftSupport?.start(it) } ?: leftSupport?.clear()
        support.right?.let { rightSupport?.start(it) } ?: rightSupport?.clear()
    }

    private fun observeMotion(support: SupportObservations, atDepth: Boolean) {
        support.left?.let { leftSupport?.observe(it, atDepth) }
        support.right?.let { rightSupport?.observe(it, atDepth) }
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

    private fun detectFrontLeg(frame: PoseFrame, base: LungeBaseAngles): LungeLeg? {
        if (frame.points[PoseLandmark.LEFT_ANKLE]?.x == frame.points[PoseLandmark.RIGHT_ANKLE]?.x) return null
        if (thresholds.splitRearTopMinDeg != null && !hasSplitStance(frame)) return null
        // Hip flexion distinguishes the stepping leg without assuming a screen-facing direction.
        val left = calculateMovementAngles(frame, LungeLeg.LEFT, base)?.frontHipAngle
        val right = calculateMovementAngles(frame, LungeLeg.RIGHT, base)?.frontHipAngle
        if (left == null || right == null) {
            if (leftSupport == null) return null
            val candidate = when {
                left != null -> LungeLeg.LEFT
                right != null -> LungeLeg.RIGHT
                else -> return null
            }
            // With a hidden knee, use the visible leg only if it is on the forward side of the hips.
            val points = pointsFor(candidate, frame) ?: return null
            val otherAnkle = frame.points[if (candidate == LungeLeg.LEFT) PoseLandmark.RIGHT_ANKLE else PoseLandmark.LEFT_ANKLE]
                ?: return null
            val step = points.ankle.x - otherAnkle.x
            return candidate.takeIf { (points.knee.x - points.hip.x) * step > 0 }
        }
        return when {
            left < right - ANGLE_EPSILON_DEG -> LungeLeg.LEFT
            right < left - ANGLE_EPSILON_DEG -> LungeLeg.RIGHT
            else -> null // Ambiguous geometry must not invent a front leg.
        }
    }

    private fun calculateBaseAngles(frame: PoseFrame): LungeBaseAngles? {
        val leftKnee = calculateKneeAngle(frame, LungeLeg.LEFT)
        val rightKnee = calculateKneeAngle(frame, LungeLeg.RIGHT)
        if (leftKnee == null && rightKnee == null || leftSupport == null && (leftKnee == null || rightKnee == null)) return null
        return LungeBaseAngles(leftKnee, rightKnee)
    }

    private fun calculateMovementAngles(
        frame: PoseFrame,
        frontLeg: LungeLeg,
        base: LungeBaseAngles
    ): LungeMovementAngles? {
        val frontKnee = kneeAngleFor(frontLeg, base) ?: return null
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
            frontKneeAngle = frontKnee,
            frontHipAngle = frontHipAngle,
            trunkInclinationDeg = trunkInclination
        )
    }

    private fun calculateKneeAngle(frame: PoseFrame, leg: LungeLeg): Double? {
        val (hip, knee, ankle) = legPoints(frame, leg) ?: return null
        val angle = AngleCalculator.calculateAngle(
            hip, knee, ankle,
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
        val shoulder = listOf(upper.first, if (leg == LungeLeg.LEFT) PoseLandmark.RIGHT_SHOULDER else PoseLandmark.LEFT_SHOULDER)
            .firstOrNull { PoseQualityEvaluator.evaluate(frame, setOf(it), poseQualityThresholds) == PoseTrackingStatus.TRACKING }
            ?.let(frame.points::get) ?: return null
        return LungeLegPoints(
            shoulder = shoulder,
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

    private fun isTop(frame: PoseFrame, angles: LungeBaseAngles, frontLeg: LungeLeg? = null): Boolean {
        val top = thresholds.kneeTopMinDeg - ANGLE_EPSILON_DEG
        val left = angles.leftKneeAngle
        val right = angles.rightKneeAngle
        if (left == null || right == null) {
            val observed = if (frontLeg == null) left ?: right else kneeAngleFor(frontLeg, angles)
            return leftSupport != null && observed != null && observed >= top
        }
        if (left >= top && right >= top) return true
        val rearMin = thresholds.splitRearTopMinDeg ?: return false
        val front = frontLeg?.let { kneeAngleFor(it, angles) } ?: maxOf(left, right)
        return front >= top && minOf(left, right) >= rearMin - ANGLE_EPSILON_DEG && hasSplitStance(frame)
    }

    private fun hasSplitStance(frame: PoseFrame): Boolean {
        fun ankle(joint: PoseLandmark) = frame.points[joint]?.takeIf {
            PoseQualityEvaluator.usable(it, FOOT_REFERENCE_QUALITY)
        }?.inImage(frame)
        val left = ankle(PoseLandmark.LEFT_ANKLE) ?: return false
        val right = ankle(PoseLandmark.RIGHT_ANKLE) ?: return false
        return abs(left.x - right.x) >= projectedLegScale(frame) * thresholds.minimumSplitFootSeparation
    }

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
        val leftKneeAngle: Double?,
        val rightKneeAngle: Double?
    )

    private data class SupportObservations(val left: MotionObservation?, val right: MotionObservation?)

    private data class LungeMovementAngles(
        val frontKneeAngle: Double,
        val frontHipAngle: Double,
        val trunkInclinationDeg: Double
    )

    private companion object {
        const val ANGLE_EPSILON_DEG = 1e-4
        val FOOT_REFERENCE_QUALITY = PoseQualityThresholds(minVisibility = 0.30f, minPresence = 0.30f)
    }
}
