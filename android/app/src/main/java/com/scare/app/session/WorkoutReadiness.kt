package com.scare.app.session

import com.scare.app.analysis.common.PoseTrackingStatus

enum class CameraReadiness { MISSING, ADJUST, READY }

/** Presentation metadata only. It does not enter saved exercise summaries or API DTOs. */
data class WorkoutReadiness(val level: CameraReadiness, val remainingSeconds: Int? = null,
    val recovering: Boolean = false)

/** A countdown can advance only on fresh, continuously eligible camera observations. */
class PreparationWindow(private val durationMs: Long) {
    init { require(durationMs >= 0) }
    private var since: Long? = null
    var lastObservationMs: Long? = null
        private set
    var view = WorkoutReadiness(CameraReadiness.MISSING)
        private set

    fun observe(tracking: PoseTrackingStatus, eligible: Boolean, preparing: Boolean, nowMs: Long): Boolean {
        if (lastObservationMs?.let { nowMs - it > MAX_OBSERVATION_GAP_MS } == true) since = null
        lastObservationMs = nowMs
        if (tracking != PoseTrackingStatus.TRACKING || !eligible) {
            since = null
            view = WorkoutReadiness(if (tracking == PoseTrackingStatus.NO_POSE) CameraReadiness.MISSING else CameraReadiness.ADJUST)
            return false
        }
        if (!preparing) { view = WorkoutReadiness(CameraReadiness.READY); return true }
        val start = since ?: nowMs.also { since = it }
        val remaining = (durationMs - (nowMs - start)).coerceAtLeast(0)
        view = WorkoutReadiness(CameraReadiness.READY, ((remaining + 999) / 1000).toInt())
        return remaining == 0L
    }

    fun isStale(nowMs: Long) = lastObservationMs?.let { nowMs - it > MAX_OBSERVATION_GAP_MS } == true
    fun reset() { since = null; lastObservationMs = null; view = WorkoutReadiness(CameraReadiness.MISSING) }
    companion object { const val MAX_OBSERVATION_GAP_MS = 2_000L }
}
