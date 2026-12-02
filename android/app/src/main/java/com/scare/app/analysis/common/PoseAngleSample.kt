package com.scare.app.analysis.common

import java.util.Collections

enum class PoseAngle {
    KNEE, LEFT_KNEE, RIGHT_KNEE, HIP, TRUNK_INCLINATION, SHANK_INCLINATION, ELBOW, BODY_ALIGNMENT,
    FRONT_KNEE_INWARD, FRONT_KNEE_DIFFERENCE
}

enum class MeasuredSide { LEFT, RIGHT }

/** Selected 2D angles from one accepted analyzer input. No landmark coordinates are retained. */
class PoseAngleSample internal constructor(
    val timestampMs: Long,
    angles: Map<PoseAngle, Double>,
    val side: MeasuredSide? = null,
    internal val depthAngle: PoseAngle? = null,
    val cameraView: CameraView? = null,
    private val depthOrder: Double? = null
) {
    val angles: Map<PoseAngle, Double> = Collections.unmodifiableMap(LinkedHashMap(angles))

    internal fun atView(view: CameraView) = PoseAngleSample(timestampMs, angles, side, depthAngle, view, depthOrder)
    internal fun observedDepth(): Double? = depthOrder ?: depthAngle?.let(angles::get)
}
