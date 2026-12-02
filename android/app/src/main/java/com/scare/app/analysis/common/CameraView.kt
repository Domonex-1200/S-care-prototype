package com.scare.app.analysis.common

import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PoseLandmark.*
import kotlin.math.abs

enum class CameraView { FRONT, SIDE, OBLIQUE, UNCONFIRMED, MIXED }

internal data class CameraViewObservation(
    val view: CameraView,
    val settling: Boolean = false,
    val assessmentView: CameraView = view,
    val conflictingDirection: Boolean = false,
    val observedView: CameraView? = null
)

/** Coarse viewpoint estimate from visible torso width. Cutoffs are subject to device validation. */
internal class CameraViewMonitor(private val quality: PoseQualityThresholds, exercise: ExerciseType? = null,
    selectedView: CameraView? = null) {
    private val profileSupport = exercise?.let { ProfileSupportContinuity(it, quality) }
    private val allowSingleVisibleSide = exercise != null && exercise != ExerciseType.SQUAT
    var view = selectedView ?: if (exercise != null && exercise != ExerciseType.SQUAT) CameraView.SIDE else CameraView.UNCONFIRMED
        private set
    private var candidate: CameraView? = null
    private var candidateFrames = 0
    private var lastCandidateMs = 0L

    fun observe(frame: PoseFrame, continuesFrontalMotion: (CameraView?) -> Boolean = { false }): CameraViewObservation {
        val observed = estimate(frame)
        if (view == CameraView.UNCONFIRMED) {
            if (observed != CameraView.FRONT && observed != CameraView.SIDE) {
                reset()
                return CameraViewObservation(view, settling = true, observedView = observed)
            }
            if (candidate != observed || frame.timestampMs - lastCandidateMs > MAX_DIRECTION_OBSERVATION_GAP_MS) {
                candidate = observed
                candidateFrames = 0
            }
            lastCandidateMs = frame.timestampMs
            if (++candidateFrames < REQUIRED_FRAMES) return CameraViewObservation(view, settling = true, observedView = observed)
            view = observed
        }
        if (observed == view) {
            if (view == CameraView.SIDE) profileSupport?.record(frame)
            return CameraViewObservation(view, observedView = observed)
        }
        val samePose = when (view) {
            CameraView.FRONT -> continuesFrontalMotion(observed)
            CameraView.SIDE -> profileSupport?.matches(frame) == true ||
                (observed == null && allowSingleVisibleSide && profileSupport?.hasVisibleSupports(frame) == true)
            else -> false
        }
        if (!samePose) reset()
        return CameraViewObservation(view, assessmentView = CameraView.UNCONFIRMED,
            conflictingDirection = !samePose, observedView = observed)
    }

    /** Discard camera evidence while retaining the workout's chosen direction. */
    fun reset() {
        candidate = null
        candidateFrames = 0
        profileSupport?.reset()
    }

    private fun estimate(frame: PoseFrame): CameraView? {
        if (frame.sourceWidth <= 0 || frame.sourceHeight <= 0 ||
            PoseQualityEvaluator.evaluate(frame, torso, quality) != PoseTrackingStatus.TRACKING) return null
        fun point(joint: PoseLandmark) = frame.points.getValue(joint).inImage(frame)
        val leftShoulder = point(LEFT_SHOULDER)
        val rightShoulder = point(RIGHT_SHOULDER)
        val leftHip = point(LEFT_HIP)
        val rightHip = point(RIGHT_HIP)
        val shoulderCenter = leftShoulder.midpoint(rightShoulder)
        val hipCenter = leftHip.midpoint(rightHip)
        val torsoLength = shoulderCenter.distanceTo(hipCenter)
        if (torsoLength < 1.0) return null
        val shoulderWidth = leftShoulder.distanceTo(rightShoulder) / torsoLength
        val hipWidth = leftHip.distanceTo(rightHip) / torsoLength
        if (!shoulderWidth.isFinite() || !hipWidth.isFinite()) return null
        // Perspective can enlarge the shoulders relative to the hips in a head-on floor exercise.
        if (minOf(shoulderWidth, hipWidth) >= FRONT_WIDTH || shoulderWidth >= 0.85 && hipWidth >= 0.50)
            return CameraView.FRONT
        if (abs(shoulderWidth - hipWidth) > 0.55) return null
        val width = (shoulderWidth + hipWidth) / 2
        val sideBoundary = SIDE_WIDTH + if (view == CameraView.SIDE) WIDTH_MARGIN else 0.0
        val frontBoundary = FRONT_WIDTH - if (view == CameraView.FRONT) WIDTH_MARGIN else 0.0
        return when {
            width <= sideBoundary -> CameraView.SIDE
            width >= frontBoundary -> CameraView.FRONT
            else -> CameraView.OBLIQUE
        }
    }

    private companion object {
        val torso = setOf(LEFT_SHOULDER, RIGHT_SHOULDER, LEFT_HIP, RIGHT_HIP)
        const val SIDE_WIDTH = 0.26
        const val FRONT_WIDTH = 0.65
        const val REQUIRED_FRAMES = 3
        const val WIDTH_MARGIN = 0.06
        const val MAX_DIRECTION_OBSERVATION_GAP_MS = 300L
    }
}

internal fun ImagePoint.midpoint(other: ImagePoint) = ImagePoint((x + other.x) / 2, (y + other.y) / 2)
