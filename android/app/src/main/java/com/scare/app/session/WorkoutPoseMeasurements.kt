package com.scare.app.session

import com.scare.app.analysis.common.MeasuredSide
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.PoseAngle
import com.scare.app.analysis.common.PoseAngleSample
import java.util.Collections

@ConsistentCopyVisibility
data class RepetitionPoseMeasurement internal constructor(
    val setNumber: Int,
    val repetitionNumber: Int,
    val side: MeasuredSide?,
    val start: PoseAngleSample?,
    val deepest: PoseAngleSample?,
    val end: PoseAngleSample?,
    val incomplete: Boolean
)

@ConsistentCopyVisibility
data class PoseAngleRange internal constructor(val minDegrees: Double, val maxDegrees: Double)

class HoldSetPoseMeasurement internal constructor(
    val setNumber: Int,
    val acceptedHoldMs: Long,
    val measuredFrames: Long,
    ranges: Map<PoseAngle, PoseAngleRange>,
    val cameraView: CameraView? = null
) {
    val ranges: Map<PoseAngle, PoseAngleRange> = Collections.unmodifiableMap(LinkedHashMap(ranges))
}

internal class RepetitionPoseCollector {
    private val completed = mutableListOf<RepetitionPoseMeasurement>()
    private var start: PoseAngleSample? = null
    private var deepest: PoseAngleSample? = null
    private var incomplete = false
    private var previousCount: Int? = null

    fun resetSegment() {
        start = null
        deepest = null
        incomplete = false
        previousCount = null
    }

    fun observe(
        before: WorkoutSessionState,
        after: WorkoutSessionState,
        isTop: Boolean,
        count: Int?,
        sample: PoseAngleSample?
    ) {
        val rawIncrease = count?.let { value -> previousCount?.let { value - it } }
        previousCount = count
        if (before.progress == WorkoutSessionProgress.PREPARING) {
            if (after.progress == WorkoutSessionProgress.MEASURING) start = sample
            return
        }
        if (before.progress != WorkoutSessionProgress.MEASURING) return

        val accepted = after.totalRepetitions - before.totalRepetitions
        if (accepted > 0) {
            val matched = accepted == 1 && rawIncrease == 1 && isTop && sample != null
            repeat(accepted) { index ->
                completed += RepetitionPoseMeasurement(
                    before.currentSetNumber, before.currentSetRepetitions + index + 1,
                    if (matched) deepest?.side ?: sample?.side else null,
                    start.takeIf { matched }, deepest.takeIf { matched }, sample.takeIf { matched },
                    !matched || incomplete || start == null || deepest?.angles.isNullOrEmpty()
                )
            }
        }

        when {
            isTop -> {
                start = sample
                deepest = null
                incomplete = false
            }
            sample == null -> {
                incomplete = true
                if (deepest == null) start = null
            }
            else -> {
                val depth = sample.observedDepth()
                val previousDepth = deepest?.observedDepth()
                if (depth != null && (previousDepth == null || depth < previousDepth ||
                    depth == previousDepth && deepest?.angles.isNullOrEmpty() && sample.angles.isNotEmpty())) {
                    deepest = sample
                }
            }
        }
    }

    fun snapshot(): List<RepetitionPoseMeasurement> = Collections.unmodifiableList(completed.toList())

    fun clear() {
        resetSegment()
        completed.clear()
    }
}
