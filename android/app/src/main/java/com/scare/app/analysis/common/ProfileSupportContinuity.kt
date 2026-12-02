package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import kotlin.math.abs

/** A confirmed profile's supports can disambiguate an apparent turn caused by the torso projection. */
internal class ProfileSupportContinuity(private val exercise: ExerciseType, private val quality: PoseQualityThresholds) {
    private val supportPairs = when (exercise) {
        ExerciseType.LUNGE, ExerciseType.SQUAT -> listOf(LEFT_ANKLE to RIGHT_ANKLE)
        ExerciseType.PUSH_UP -> listOf(LEFT_WRIST to LEFT_ANKLE, RIGHT_WRIST to RIGHT_ANKLE)
        ExerciseType.PLANK -> listOf(LEFT_ELBOW to LEFT_ANKLE, RIGHT_ELBOW to RIGHT_ANKLE)
    }
    private val supportJoints = supportPairs.flatMap { (a, b) -> listOf(a, b) }.toSet()
    private val minimumSpanRatio = if (exercise == ExerciseType.LUNGE) 0.55 else 1.30
    private var reference: Reference? = null
    private var lastVerifiedAt = 0L

    fun record(frame: PoseFrame) {
        val points = supports(frame)
        val torsoLength = torsoLength(frame)
        val pairs = visiblePairs(points, torsoLength)
        val span = pairs.maxOfOrNull { (a, b) -> abs(points.getValue(a).x - points.getValue(b).x) }
        reference = if (torsoLength > 1.0 && span != null) Reference(points, pairs, maxOf(span, torsoLength)) else null
        lastVerifiedAt = frame.timestampMs
    }

    fun hasVisibleSupports(frame: PoseFrame): Boolean {
        val length = torsoLength(frame)
        return length > 1.0 && visiblePairs(supports(frame), length).isNotEmpty()
    }

    private fun visiblePairs(points: Map<PoseLandmark, ImagePoint>, torsoLength: Double) =
        supportPairs.filter { (a, b) ->
            val first = points[a] ?: return@filter false
            val second = points[b] ?: return@filter false
            val width = abs(first.x - second.x)
            exercise == ExerciseType.SQUAT || width >= torsoLength * minimumSpanRatio && width > abs(first.y - second.y)
        }

    private fun torsoLength(frame: PoseFrame) =
        maxOf(torsoLength(frame, LEFT_SHOULDER, LEFT_HIP), torsoLength(frame, RIGHT_SHOULDER, RIGHT_HIP))

    fun matches(frame: PoseFrame): Boolean {
        val original = reference ?: return false
        if (frame.timestampMs - lastVerifiedAt !in 1..MAX_GAP_MS) return false
        val current = supports(frame)
        if (original.pairs.none { (a, b) -> a in current && b in current }) return false
        if (original.points.any { (joint, anchor) ->
                current[joint]?.let { it.distanceTo(anchor) > original.span * MAX_DRIFT_FRACTION } == true
            }) return false
        lastVerifiedAt = frame.timestampMs
        return true
    }

    fun reset() {
        reference = null
        lastVerifiedAt = 0L
    }

    private fun supports(frame: PoseFrame): Map<PoseLandmark, ImagePoint> = supportJoints.mapNotNull { joint ->
        point(frame, joint)?.let { joint to it }
    }.toMap()

    private fun torsoLength(frame: PoseFrame, shoulder: PoseLandmark, hip: PoseLandmark): Double {
        val top = point(frame, shoulder) ?: return 0.0
        val bottom = point(frame, hip) ?: return 0.0
        return top.distanceTo(bottom)
    }

    private fun point(frame: PoseFrame, joint: PoseLandmark): ImagePoint? = frame.points[joint]
        ?.takeIf { PoseQualityEvaluator.usable(it, quality) }?.inImage(frame)

    private data class Reference(val points: Map<PoseLandmark, ImagePoint>,
        val pairs: List<Pair<PoseLandmark, PoseLandmark>>, val span: Double)

    private companion object {
        const val MAX_GAP_MS = 450L
        const val MAX_DRIFT_FRACTION = 0.15
    }
}
