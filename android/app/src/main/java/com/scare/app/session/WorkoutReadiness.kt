package com.scare.app.session

import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.CameraView

enum class CameraReadiness { MISSING, ADJUST, READY }

/** Presentation metadata only. It does not enter saved exercise summaries or API DTOs. */
data class WorkoutReadiness(val level: CameraReadiness, val remainingSeconds: Int? = null,
    val recovering: Boolean = false, val cameraView: CameraView? = null, val awaitingCameraView: Boolean = false)

/** A countdown can advance only on fresh, continuously eligible camera observations. */
class PreparationWindow(private val durationMs: Long, private val recoveryDurationMs: Long = durationMs) {
    init { require(durationMs >= 0 && recoveryDurationMs >= 0) }
    private var since: Long? = null
    private var lastEligibleMs: Long? = null
    var lastObservationMs: Long? = null
        private set
    var view = WorkoutReadiness(CameraReadiness.MISSING)
        private set

    fun observe(tracking: PoseTrackingStatus, eligible: Boolean, preparing: Boolean, nowMs: Long,
        recovering: Boolean = false, restAlreadyCounted: Boolean = false): Boolean {
        if (isStale(nowMs)) reset()
        lastObservationMs = nowMs
        if (tracking != PoseTrackingStatus.TRACKING || !eligible) {
            val briefMiss = lastEligibleMs?.let { nowMs - it <= PREPARATION_JITTER_MS } == true
            if (!briefMiss) since = null
            view = WorkoutReadiness(if (tracking == PoseTrackingStatus.NO_POSE) CameraReadiness.MISSING else CameraReadiness.ADJUST)
            return false
        }
        if (view.level != CameraReadiness.READY &&
            lastEligibleMs?.let { nowMs - it > PREPARATION_JITTER_MS } == true
        ) since = null
        lastEligibleMs = nowMs
        if (!preparing) { view = WorkoutReadiness(CameraReadiness.READY); return true }
        val start = since ?: nowMs.also { since = it }
        val budget = when {
            restAlreadyCounted -> 0L
            recovering -> recoveryDurationMs
            else -> durationMs
        }
        val remaining = (budget - (nowMs - start)).coerceAtLeast(0)
        view = WorkoutReadiness(CameraReadiness.READY, ((remaining + 999) / 1000).toInt())
        return remaining == 0L
    }

    fun isStale(nowMs: Long) = lastObservationMs?.let { nowMs - it > MAX_OBSERVATION_GAP_MS } == true
    fun needsRecovery(nowMs: Long) = lastEligibleMs?.let { nowMs - it >= RECOVERY_GRACE_MS } == true

    fun reset() {
        since = null
        lastEligibleMs = null
        lastObservationMs = null
        view = WorkoutReadiness(CameraReadiness.MISSING)
    }

    companion object {
        const val MAX_OBSERVATION_GAP_MS = 2_000L
        private const val PREPARATION_JITTER_MS = 350L
        private const val RECOVERY_GRACE_MS = 1_250L
    }
}
