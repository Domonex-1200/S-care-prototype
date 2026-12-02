package com.scare.app.presentation.exercise.session

import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.ImagePoint
import com.scare.app.analysis.common.PoseQualityEvaluator
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.inImage
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import kotlin.math.abs

internal enum class UnclassifiedMovement { JOINT_TRACKING_INCOMPLETE, EXERCISE_PHASE_UNCONFIRMED }

/** Finds a visible down-and-return motion for diagnostics only, with fewer joints than the analyzer needs. */
internal class UnclassifiedMovementMonitor(
    exercise: ExerciseType,
    private val quality: PoseQualityThresholds
) {
    private val pushUp = exercise == ExerciseType.PUSH_UP
    private var baseline: List<Observation?>? = null
    private var lastFrameMs: Long? = null
    private var firstLoweredMs: Long? = null
    private var loweredSide: Int? = null
    private var loweredFrames = 0
    private var analyzerSawMovement = false
    private var lostJointTracking = false

    fun observe(frame: PoseFrame, tracking: PoseTrackingStatus, analyzerInMotion: Boolean,
        repetitionResolved: Boolean): UnclassifiedMovement? {
        if (lastFrameMs?.let { frame.timestampMs - it > MAX_FRAME_GAP_MS } == true || repetitionResolved) reset()
        lastFrameMs = frame.timestampMs
        val current = observeJoints(frame)
        val start = baseline
        if (start == null || repetitionResolved || current.none { it != null }) {
            resetCycle(current, analyzerInMotion)
            return null
        }
        val candidates = current.indices.mapNotNull { index ->
            if (loweredSide != null && index != loweredSide) return@mapNotNull null
            val pose = current[index] ?: return@mapNotNull null
            val origin = start[index] ?: return@mapNotNull null
            if (pose.support.distanceTo(origin.support) > origin.scale * MAX_SUPPORT_DRIFT) return@mapNotNull null
            index to ((pose.relativeHeight - origin.relativeHeight) / origin.scale)
        }
        val largest = candidates.maxByOrNull { it.second }
        if (largest == null || largest.second < -RETURN_BAND ||
            firstLoweredMs?.let { frame.timestampMs - it > MAX_CYCLE_MS } == true
        ) {
            resetCycle(current, analyzerInMotion)
            return null
        }
        val (side, travel) = largest
        analyzerSawMovement = analyzerSawMovement || analyzerInMotion
        if (travel >= LOWERED_TRAVEL) {
            if (firstLoweredMs == null) {
                firstLoweredMs = frame.timestampMs
                loweredSide = side
            }
            loweredFrames++
            lostJointTracking = lostJointTracking || tracking != PoseTrackingStatus.TRACKING
        }
        if (abs(travel) > RETURN_BAND) return null
        val unclassified = loweredFrames >= 2 && !analyzerSawMovement &&
            firstLoweredMs?.let { frame.timestampMs - it >= MIN_VISIBLE_MOTION_MS } == true
        val reason = if (!unclassified) null else if (lostJointTracking)
            UnclassifiedMovement.JOINT_TRACKING_INCOMPLETE else UnclassifiedMovement.EXERCISE_PHASE_UNCONFIRMED
        if (loweredFrames > 0 || (analyzerSawMovement && !analyzerInMotion)) {
            resetCycle(current, analyzerInMotion)
        }
        return reason
    }

    fun reset() {
        lastFrameMs = null
        resetCycle(null, false)
    }

    private fun resetCycle(observations: List<Observation?>?, inMotion: Boolean) {
        baseline = observations
        firstLoweredMs = null
        loweredSide = null
        loweredFrames = 0
        analyzerSawMovement = inMotion
        lostJointTracking = false
    }

    private fun observeJoints(frame: PoseFrame): List<Observation?> {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0) return emptyList()
        fun point(joint: PoseLandmark): ImagePoint? = frame.points[joint]?.takeIf {
            PoseQualityEvaluator.usable(it, quality)
        }?.inImage(frame)
        fun side(shoulder: PoseLandmark, hip: PoseLandmark, support: PoseLandmark): Observation? {
            val top = point(shoulder) ?: return null
            val bottom = point(hip) ?: return null
            val anchor = point(support) ?: return null
            val scale = top.distanceTo(bottom).takeIf { it >= 1.0 } ?: return null
            return Observation(anchor, (if (pushUp) top.y else bottom.y) - anchor.y, scale)
        }
        return listOf(
            side(LEFT_SHOULDER, LEFT_HIP, if (pushUp) LEFT_WRIST else LEFT_ANKLE),
            side(RIGHT_SHOULDER, RIGHT_HIP, if (pushUp) RIGHT_WRIST else RIGHT_ANKLE)
        )
    }

    private data class Observation(val support: ImagePoint, val relativeHeight: Double, val scale: Double)

    private companion object {
        const val LOWERED_TRAVEL = 0.17
        const val RETURN_BAND = 0.07
        const val MAX_SUPPORT_DRIFT = 0.20
        const val MAX_FRAME_GAP_MS = 450L
        const val MAX_CYCLE_MS = 8_000L
        const val MIN_VISIBLE_MOTION_MS = 150L
    }
}
