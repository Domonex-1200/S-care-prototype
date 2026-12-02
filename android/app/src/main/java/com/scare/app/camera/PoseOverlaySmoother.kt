package com.scare.app.camera

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import kotlin.math.hypot

/** Filters the drawing layer only. The original frame still supplies exercise analysis. */
internal class PoseOverlaySmoother {
    private var previous: PoseFrame? = null
    private var pendingJumps = emptyMap<PoseLandmark, PosePoint>()

    fun reset() {
        previous = null
        pendingJumps = emptyMap()
    }

    fun update(raw: PoseFrame): PoseFrame {
        val reliable = raw.points.filterValues { it.drawable() }
        val last = previous
        if (last != null && raw.timestampMs <= last.timestampMs) return last
        val delta = raw.timestampMs - (last?.timestampMs ?: raw.timestampMs)
        if (last == null || delta > MAX_GAP_MS || reliable.isEmpty() ||
            raw.sourceWidth != last.sourceWidth || raw.sourceHeight != last.sourceHeight) {
            pendingJumps = emptyMap()
            return raw.copy(points = reliable).also { previous = it }
        }
        val nextJumps = mutableMapOf<PoseLandmark, PosePoint>()
        val points = reliable.mapValues { (landmark, incoming) ->
            val drawn = last.points[landmark] ?: return@mapValues incoming
            val movement = drawn.distanceTo(incoming)
            if (movement > LARGE_JUMP) {
                val confirmed = pendingJumps[landmark]?.distanceTo(incoming)?.let { it <= JUMP_AGREEMENT } == true
                if (confirmed) return@mapValues incoming
                nextJumps[landmark] = incoming
                return@mapValues drawn
            }
            val responseMs = if (movement > RESPONSIVE_MOVEMENT) 34f else 88f
            val weight = delta / (delta + responseMs)
            incoming.copy(x = drawn.x + (incoming.x - drawn.x) * weight,
                y = drawn.y + (incoming.y - drawn.y) * weight)
        }
        pendingJumps = nextJumps
        return raw.copy(points = points).also { previous = it }
    }

    private fun PosePoint.drawable() = x in 0f..1f && y in 0f..1f &&
        (visibility == null || visibility >= MIN_DRAW_CONFIDENCE) &&
        (presence == null || presence >= MIN_DRAW_CONFIDENCE)

    private fun PosePoint.distanceTo(other: PosePoint) = hypot(x - other.x, y - other.y)

    companion object {
        internal const val MAX_GAP_MS = 280L
        private const val MIN_DRAW_CONFIDENCE = 0.55f
        private const val RESPONSIVE_MOVEMENT = 0.035f
        private const val LARGE_JUMP = 0.12f
        private const val JUMP_AGREEMENT = 0.065f
    }
}
