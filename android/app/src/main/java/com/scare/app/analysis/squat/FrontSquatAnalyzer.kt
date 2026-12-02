package com.scare.app.analysis.squat

import com.scare.app.analysis.common.*
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import kotlin.math.abs

/** The frontal count uses body travel. The frontal assessment uses projected knee alignment. */
internal class FrontSquatAnalyzer(private val quality: PoseQualityThresholds, private val standingKneeMinDeg: Double) {
    private var startingPose: Pose? = null
    private var count = 0
    private var passedBottom = false
    private var leftTop = false
    var repetitionRejection: RepetitionRejection? = null
        private set
    private val motion = RepetitionMotionEvidence(
        RepetitionMotionThresholds(MIN_TRAVEL, MAX_FOOT_DRIFT)
    )

    fun continuesFrontalMotion(frame: PoseFrame, requireStableSupport: Boolean): Boolean {
        val start = startingPose ?: return false
        val minimumDrop = start.motion.bodyScale * RETURN_TOLERANCE
        // Direction stays locked through a centered descent. The repetition still needs stable foot support.
        if (!requireStableSupport && centeredTorsoDrop(frame, start)?.isLowered(minimumDrop) == true) return true
        val current = pose(frame, assessKnees = false) ?: return waitingForFootSupport(frame)
        if (!sameFootprint(start.motion, current.motion.support, checkNotNull(current.motion.secondarySupport))) return false
        return leftTop || passedBottom || (current.motion.relativeHeight - start.motion.relativeHeight > minimumDrop &&
            current.shoulderHeight - start.shoulderHeight > minimumDrop)
    }

    fun waitingForFootSupport(frame: PoseFrame): Boolean {
        val start = startingPose ?: return false
        val drop = centeredTorsoDrop(frame, start) ?: return false
        val minimumDrop = start.motion.bodyScale * RETURN_TOLERANCE
        val returning = (leftTop || passedBottom) && drop.hips >= -minimumDrop && drop.shoulders >= -minimumDrop
        if (!drop.isLowered(minimumDrop) && !returning) return false
        return foot(frame, LEFT_FOOT, start.leftFoot) == null || foot(frame, RIGHT_FOOT, start.rightFoot) == null
    }

    private fun centeredTorsoDrop(frame: PoseFrame, start: Pose): TorsoDrop? {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) return null
        val left = bodySide(frame, LEFT_SHOULDER, LEFT_HIP) ?: return null
        val right = bodySide(frame, RIGHT_SHOULDER, RIGHT_HIP) ?: return null
        val hips = left.hip.midpoint(right.hip)
        val startHips = start.left.hip.midpoint(start.right.hip)
        val shoulders = left.shoulder.midpoint(right.shoulder)
        val startShoulders = start.left.shoulder.midpoint(start.right.shoulder)
        if (abs(hips.x - startHips.x) > start.motion.bodyScale * MIN_TRAVEL) return null
        return TorsoDrop(hips.y - startHips.y, shoulders.y - startShoulders.y)
    }

    fun analyze(frame: PoseFrame, assessKnees: Boolean, requireStandingReturn: Boolean,
        measure: (PoseAngleSample) -> Unit): FrameAnalysisResult {
        repetitionRejection = null
        val pose = pose(frame, assessKnees)
        if (pose == null) return result(frame, null,
            if (frame.points.isEmpty()) PoseTrackingStatus.NO_POSE else PoseTrackingStatus.LOW_CONFIDENCE)
        val baseline = startingPose
        if (baseline == null) {
            if (!pose.standing || requireStandingReturn && !hasExtendedKnees(frame)) return result(frame, null)
            start(pose)
            measure(sample(frame, pose, pose))
            return result(frame, SquatPhase.TOP)
        }
        val drop = (pose.motion.relativeHeight - baseline.motion.relativeHeight) / baseline.motion.bodyScale
        val shouldersDrop = (pose.shoulderHeight - baseline.shoulderHeight) / baseline.motion.bodyScale
        val atDepth = drop >= MIN_TRAVEL && shouldersDrop >= MIN_TRAVEL
        val atTop = pose.standing && drop <= RETURN_TOLERANCE && abs(shouldersDrop) <= RETURN_TOLERANCE
        motion.observe(pose.motion, atDepth)
        val measured = sample(frame, pose, baseline, drop)
        measure(measured)
        val phase = when {
            atTop -> {
                if (passedBottom) {
                    repetitionRejection = motion.rejectionAt(pose.motion)
                    if (repetitionRejection == null) count++
                } else if (leftTop) repetitionRejection = RepetitionRejection.DEPTH_OR_BEND
                start(pose)
                SquatPhase.TOP
            }
            atDepth -> {
                passedBottom = true
                SquatPhase.BOTTOM
            }
            passedBottom -> SquatPhase.ASCENDING
            else -> {
                leftTop = true
                SquatPhase.DESCENDING
            }
        }
        val feedback = if (phase == SquatPhase.BOTTOM) buildList {
            if ((measured.angles[PoseAngle.FRONT_KNEE_INWARD] ?: 0.0) > INWARD_WARNING_DEG)
                add(PostureFeedback(SquatFeedbackCode.KNEE_INWARD, FeedbackSeverity.WARNING, BodyPart.KNEE))
            if ((measured.angles[PoseAngle.FRONT_KNEE_DIFFERENCE] ?: 0.0) > DIFFERENCE_WARNING_DEG)
                add(PostureFeedback(SquatFeedbackCode.ASYMMETRY, FeedbackSeverity.WARNING, BodyPart.KNEE))
        } else emptyList()
        return result(frame, phase, feedback = feedback)
    }

    fun reset() {
        discardMotion()
        count = 0
    }

    private fun discardMotion() {
        startingPose = null
        passedBottom = false
        leftTop = false
        motion.clear()
        repetitionRejection = null
    }

    private fun start(pose: Pose) {
        startingPose = pose
        passedBottom = false
        leftTop = false
        motion.start(pose.motion)
    }

    private fun sample(frame: PoseFrame, pose: Pose, baseline: Pose, drop: Double = 0.0): PoseAngleSample {
        val current = pose.knees
        val start = baseline.knees
        val angles = if (current != null && start != null) {
            val left = current.left - start.left
            val right = current.right - start.right
            mapOf(
                PoseAngle.FRONT_KNEE_INWARD to maxOf(0.0, left, right).coerceAtMost(180.0),
                PoseAngle.FRONT_KNEE_DIFFERENCE to abs(left - right).coerceAtMost(180.0)
            )
        } else emptyMap()
        // Keep the observed depth so a missing angle at the lowest point cannot be replaced by a shallower sample.
        return PoseAngleSample(frame.timestampMs, angles, cameraView = CameraView.FRONT, depthOrder = -drop)
    }

    private fun pose(frame: PoseFrame, assessKnees: Boolean): Pose? {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) return null
        val leftFoot = foot(frame, LEFT_FOOT, startingPose?.leftFoot) ?: return null
        val rightFoot = foot(frame, RIGHT_FOOT, startingPose?.rightFoot) ?: return null
        val left = bodySide(frame, LEFT_SHOULDER, LEFT_HIP)
        val right = bodySide(frame, RIGHT_SHOULDER, RIGHT_HIP)
        if (left == null || right == null) return partialPose(frame.timestampMs, left, right, leftFoot, rightFoot)
        val leftAnkle = leftFoot.support
        val rightAnkle = rightFoot.support
        val leftHip = left.hip
        val rightHip = right.hip
        val leftKnee = point(frame, LEFT_KNEE)
        val rightKnee = point(frame, RIGHT_KNEE)
        val hips = leftHip.midpoint(rightHip)
        val feet = leftAnkle.midpoint(rightAnkle)
        val shoulders = left.shoulder.midpoint(right.shoulder)
        fun legLength(hip: ImagePoint, knee: ImagePoint?, ankle: ImagePoint) = if (knee == null)
            hip.distanceTo(ankle) else hip.distanceTo(knee) + knee.distanceTo(ankle)
        val scale = (legLength(leftHip, leftKnee, leftAnkle) + legLength(rightHip, rightKnee, rightAnkle)) / 2.0
        val torso = hips.distanceTo(shoulders)
        if (!scale.isFinite() || scale <= 1.0 || !torso.isFinite() || torso <= 1.0 ||
            abs(leftAnkle.x - rightAnkle.x) < scale * MIN_STANCE_WIDTH
        ) return null
        fun inward(hip: ImagePoint, knee: ImagePoint, ankle: ImagePoint, joint: PoseLandmark): Double? {
            val span = ankle.y - hip.y
            if (span <= 0.0) return null
            val straightX = hip.x + (ankle.x - hip.x) * (knee.y - hip.y) / span
            val left = joint == LEFT_KNEE
            val angle = AngleCalculator.calculateAngle(
                frame.points.getValue(if (left) LEFT_HIP else RIGHT_HIP), frame.points.getValue(joint),
                frame.points.getValue(if (left) LEFT_ANKLE else RIGHT_ANKLE), frame.sourceWidth, frame.sourceHeight)
            if (!angle.isFinite()) return null
            val towardsCenter = (feet.x - ankle.x) * (knee.x - straightX)
            return if (towardsCenter >= 0.0) 180.0 - angle else angle - 180.0
        }
        val knees = if (assessKnees && leftFoot.ankleObserved && rightFoot.ankleObserved &&
            leftKnee != null && rightKnee != null) {
            val leftInward = inward(leftHip, leftKnee, leftAnkle, LEFT_KNEE)
            val rightInward = inward(rightHip, rightKnee, rightAnkle, RIGHT_KNEE)
            if (leftInward != null && rightInward != null) KneeAlignment(leftInward, rightInward) else null
        } else null
        return Pose(
            MotionObservation(frame.timestampMs, ImagePoint(hips.x, hips.y - feet.y + leftAnkle.y),
                leftAnkle, rightAnkle, scale),
            shoulders.y - feet.y,
            standing = feet.y - hips.y >= torso * MIN_STANDING_RATIO &&
                hips.y - shoulders.y >= torso * MIN_UPRIGHT_FRACTION,
            left = left,
            right = right,
            leftFoot = leftFoot,
            rightFoot = rightFoot,
            knees = knees
        )
    }

    private fun point(frame: PoseFrame, joint: PoseLandmark) = frame.points[joint]
        ?.takeIf { PoseQualityEvaluator.usable(it, quality) }?.inImage(frame)

    private fun hasExtendedKnees(frame: PoseFrame): Boolean {
        fun extended(hip: PoseLandmark, knee: PoseLandmark, ankle: PoseLandmark): Boolean {
            val chain = listOf(hip, knee, ankle).map { frame.points[it] }
            if (chain.any { !PoseQualityEvaluator.usable(it, quality) }) return false
            val (a, b, c) = chain.filterNotNull()
            return AngleCalculator.calculateAngle(a, b, c, frame.sourceWidth, frame.sourceHeight) >= standingKneeMinDeg
        }
        return extended(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE) && extended(RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE)
    }

    private fun bodySide(frame: PoseFrame, shoulder: PoseLandmark, hip: PoseLandmark): BodySide? {
        val upper = point(frame, shoulder) ?: return null
        return BodySide(upper, point(frame, hip) ?: return null)
    }

    private fun foot(frame: PoseFrame, joints: FootJoints, reference: FootSupport?): FootSupport? {
        val ankle = point(frame, joints.ankle)
        val heel = point(frame, joints.heel)
        val toe = point(frame, joints.toe)
        if (ankle != null) return FootSupport(ankle, heel, toe, ankleObserved = true)
        val start = startingPose ?: return null
        val previous = reference ?: return null
        fun shift(current: ImagePoint?, original: ImagePoint?) = if (current != null && original != null)
            ImagePoint(current.x - original.x, current.y - original.y) else null
        val shifts = listOfNotNull(shift(heel, previous.heel), shift(toe, previous.toe))
        val maxDrift = start.motion.bodyScale * MAX_FOOT_DRIFT
        if (shifts.isEmpty() || shifts.any { it.distanceTo(ZERO_OFFSET) > maxDrift }) return null
        // A stable marker only locates the support relative to standing. It cannot supply an ankle angle.
        val support = ImagePoint(previous.support.x + shifts.map { it.x }.average(),
            previous.support.y + shifts.map { it.y }.average())
        return FootSupport(support, heel, toe, ankleObserved = false)
    }

    /** Compare the same visible shoulder and hip to the standing frame when the other side is obscured. */
    private fun partialPose(timestampMs: Long, left: BodySide?, right: BodySide?,
        leftFoot: FootSupport, rightFoot: FootSupport): Pose? {
        val start = startingPose ?: return null
        val current = left ?: right ?: return null
        val reference = if (left != null) start.left else start.right
        val leftAnkle = leftFoot.support
        val rightAnkle = rightFoot.support
        if (!sameFootprint(start.motion, leftAnkle, rightAnkle)) return null
        val feetShift = (leftAnkle.y + rightAnkle.y - start.motion.support.y -
            checkNotNull(start.motion.secondarySupport).y) / 2.0
        val hipChange = current.hip.y - reference.hip.y - feetShift
        val shoulderChange = current.shoulder.y - reference.shoulder.y - feetShift
        return start.copy(
            motion = start.motion.copy(timestampMs = timestampMs,
                moving = start.motion.moving.copy(y = start.motion.relativeHeight + hipChange + leftAnkle.y),
                support = leftAnkle, secondarySupport = rightAnkle),
            shoulderHeight = start.shoulderHeight + shoulderChange,
            standing = false,
            knees = null
        )
    }

    private fun sameFootprint(start: MotionObservation, leftFoot: ImagePoint, rightFoot: ImagePoint): Boolean {
        val maxDrift = start.bodyScale * MAX_FOOT_DRIFT
        return leftFoot.distanceTo(start.support) <= maxDrift &&
            rightFoot.distanceTo(checkNotNull(start.secondarySupport)) <= maxDrift
    }

    private fun result(frame: PoseFrame, phase: SquatPhase?, tracking: PoseTrackingStatus = PoseTrackingStatus.TRACKING,
        feedback: List<PostureFeedback> = emptyList()) =
        FrameAnalysisResult(ExerciseType.SQUAT, frame.timestampMs, tracking, phase, count, null, feedback)

    private data class Pose(val motion: MotionObservation, val shoulderHeight: Double, val standing: Boolean,
        val left: BodySide, val right: BodySide, val leftFoot: FootSupport, val rightFoot: FootSupport,
        val knees: KneeAlignment?)

    private data class BodySide(val shoulder: ImagePoint, val hip: ImagePoint)

    private data class TorsoDrop(val hips: Double, val shoulders: Double) {
        fun isLowered(minimum: Double) = hips > minimum && shoulders > minimum
    }

    private data class KneeAlignment(val left: Double, val right: Double)

    private data class FootJoints(val ankle: PoseLandmark, val heel: PoseLandmark, val toe: PoseLandmark)

    private data class FootSupport(val support: ImagePoint, val heel: ImagePoint?, val toe: ImagePoint?,
        val ankleObserved: Boolean)

    private companion object {
        val LEFT_FOOT = FootJoints(LEFT_ANKLE, LEFT_HEEL, LEFT_FOOT_INDEX)
        val RIGHT_FOOT = FootJoints(RIGHT_ANKLE, RIGHT_HEEL, RIGHT_FOOT_INDEX)
        val ZERO_OFFSET = ImagePoint(0.0, 0.0)
        const val MIN_TRAVEL = 0.18 // fraction of projected leg length
        const val MAX_FOOT_DRIFT = 0.10
        const val RETURN_TOLERANCE = 0.10
        const val MIN_STANDING_RATIO = 1.32
        const val MIN_UPRIGHT_FRACTION = 0.85
        const val MIN_STANCE_WIDTH = 0.15
        const val INWARD_WARNING_DEG = 10.0
        const val DIFFERENCE_WARNING_DEG = 12.0
    }
}
