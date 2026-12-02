package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PosePoint
import kotlin.math.hypot

/** Trial geometry values, expressed in fractions of a body segment rather than camera pixels. */
data class RepetitionMotionThresholds(
    val minimumTravel: Double,
    val maximumSupportDrift: Double,
    val depthToleranceDeg: Double = 5.0,
    val minimumDurationMs: Long = 220,
    val maximumFrameGapMs: Long = 450,
    val minimumSecondaryTravel: Double? = null
)

internal data class ImagePoint(val x: Double, val y: Double) {
    fun distanceTo(other: ImagePoint) = hypot(x - other.x, y - other.y)
}

internal fun PosePoint.inImage(frame: PoseFrame) =
    ImagePoint(x.toDouble() * frame.sourceWidth, y.toDouble() * frame.sourceHeight)

internal data class MotionObservation(
    val timestampMs: Long,
    val moving: ImagePoint,
    val support: ImagePoint,
    val secondarySupport: ImagePoint?,
    val bodyScale: Double,
    val secondaryMoving: ImagePoint? = null,
    val footSupport: FootSupport? = null
) {
    val relativeHeight get() = moving.y - support.y
    val secondaryRelativeHeight get() = secondaryMoving?.let { it.y - support.y }
}

internal data class FootSupport(val heel: ImagePoint?, val toe: ImagePoint) {
    val heelHeight get() = heel?.let { toe.y - it.y }
}

internal enum class RepetitionRejection {
    OBSERVATION_GAP, SUPPORT_MOVED, DEPTH_OR_BEND, BODY_ALIGNMENT, BODY_TRAVEL, UNCONFIRMED_DEPTH, TOO_FAST, RETURN_TRAVEL
}

/** A valid repetition has a stable support, measured lowering and measured return. */
internal class RepetitionMotionEvidence(private val thresholds: RepetitionMotionThresholds) {
    private var top: MotionObservation? = null
    private var lastObservedTime = 0L
    private var stableSupportInterrupted = false
    private val bottoms = mutableListOf<MotionObservation>()
    private var continuous = false
    private var sawDepth = false
    private var sawStableDepth = false
    private var sawAlignedDepth = false
    private var lastStable: MotionObservation? = null
    private var pendingBottom: PendingBottom? = null
    private var rejectedDepthSpike = false

    fun start(frame: MotionObservation) {
        top = frame.takeIf { it.bodyScale.isFinite() && it.bodyScale > 0.0 }
        lastObservedTime = frame.timestampMs
        stableSupportInterrupted = false
        bottoms.clear()
        continuous = top != null
        sawDepth = false
        sawStableDepth = false
        sawAlignedDepth = false
        lastStable = top
        pendingBottom = null
        rejectedDepthSpike = false
    }

    fun observe(observation: MotionObservation, atDepth: Boolean, aligned: Boolean = true) {
        val initial = top ?: return
        sawDepth = sawDepth || atDepth
        val gap = observation.timestampMs - lastObservedTime
        continuous = continuous && gap in 1..thresholds.maximumFrameGapMs
        lastObservedTime = observation.timestampMs
        if (!continuous) return
        val previousStable = lastStable ?: return
        // Camera continuity and a verified planted support are independent.
        if (observation.timestampMs - previousStable.timestampMs > thresholds.maximumFrameGapMs) {
            stableSupportInterrupted = true
        }
        val drift = thresholds.maximumSupportDrift * initial.bodyScale
        val extraDrift = initial.secondarySupport?.let { anchor ->
            observation.secondarySupport?.distanceTo(anchor) ?: Double.POSITIVE_INFINITY
        } ?: 0.0
        val initialFoot = initial.footSupport
        val observedFoot = observation.footSupport
        val frame = if (initialFoot != null && observedFoot != null) {
            // A planted forefoot can support a completed rep even when the heel lifts.
            if (observedFoot.toe.distanceTo(initialFoot.toe) > drift) return
            val offset = observedFoot.toe.y - initialFoot.toe.y
            observation.copy(support = initial.support.copy(y = initial.support.y + offset))
        } else observation
        if (frame.support.distanceTo(initial.support) > drift || extraDrift > drift) return
        pendingBottom?.let { bottom ->
            val before = bottom.before
            // A single excursion between two close, near-start observations is not a measured depth.
            val isolated = before != null &&
                frame.timestampMs - before.timestampMs < thresholds.minimumDurationMs &&
                !hasTravel(before, initial, initial.bodyScale * NEIGHBOR_TRAVEL_FRACTION) &&
                !hasTravel(frame, initial, initial.bodyScale * NEIGHBOR_TRAVEL_FRACTION)
            if (isolated) rejectedDepthSpike = true else recordBottom(bottom.observation)
        }
        pendingBottom = null
        if (atDepth) {
            sawStableDepth = true
            sawAlignedDepth = sawAlignedDepth || aligned
            if (aligned && hasTravel(frame, initial, initial.bodyScale)) {
                pendingBottom = PendingBottom(lastStable, frame)
            }
        }
        lastStable = frame
    }

    fun rejectionAt(end: MotionObservation): RepetitionRejection? {
        val initial = top ?: return RepetitionRejection.OBSERVATION_GAP
        return when {
            !continuous -> RepetitionRejection.OBSERVATION_GAP
            stableSupportInterrupted || end.timestampMs != lastStable?.timestampMs -> RepetitionRejection.SUPPORT_MOVED
            !sawDepth -> RepetitionRejection.DEPTH_OR_BEND
            !sawStableDepth -> RepetitionRejection.SUPPORT_MOVED
            !sawAlignedDepth -> RepetitionRejection.BODY_ALIGNMENT
            bottoms.isEmpty() && rejectedDepthSpike -> RepetitionRejection.UNCONFIRMED_DEPTH
            bottoms.isEmpty() -> RepetitionRejection.BODY_TRAVEL
            end.timestampMs - initial.timestampMs < thresholds.minimumDurationMs -> RepetitionRejection.TOO_FAST
            bottoms.none { hasTravel(it, checkNotNull(lastStable), initial.bodyScale) } -> RepetitionRejection.RETURN_TRAVEL
            else -> null
        }
    }

    private fun recordBottom(frame: MotionObservation) {
        // Keep coordinated observations. The deepest shoulder frame can have less hip travel
        // than a nearby frame that satisfies both return requirements at once.
        if (bottoms.any { dominates(it, frame) }) return
        bottoms.removeAll { dominates(frame, it) }
        bottoms += frame
        if (bottoms.size > MAX_BOTTOM_CANDIDATES) {
            bottoms.sortBy { it.relativeHeight }
            val redundant = (1 until bottoms.lastIndex).minBy { index ->
                bottoms[index + 1].relativeHeight - bottoms[index - 1].relativeHeight
            }
            bottoms.removeAt(redundant)
        }
    }

    private fun dominates(first: MotionObservation, second: MotionObservation): Boolean =
        first.relativeHeight >= second.relativeHeight && (thresholds.minimumSecondaryTravel == null ||
            checkNotNull(first.secondaryRelativeHeight) >= checkNotNull(second.secondaryRelativeHeight))

    private fun hasTravel(lowered: MotionObservation, raised: MotionObservation, scale: Double): Boolean {
        val movedEnough = lowered.relativeHeight - raised.relativeHeight >= thresholds.minimumTravel * scale
        if (!movedEnough) return false
        val secondaryTravel = thresholds.minimumSecondaryTravel ?: return true
        val loweredHeight = lowered.secondaryRelativeHeight ?: return false
        val raisedHeight = raised.secondaryRelativeHeight ?: return false
        return loweredHeight - raisedHeight >= secondaryTravel * scale
    }

    fun clear() {
        top = null
        bottoms.clear()
        continuous = false
        lastStable = null
        pendingBottom = null
    }

    private data class PendingBottom(val before: MotionObservation?, val observation: MotionObservation)

    private companion object {
        const val MAX_BOTTOM_CANDIDATES = 32
        const val NEIGHBOR_TRAVEL_FRACTION = 0.5
    }
}
