package com.scare.app.analysis.common

import java.util.Collections

enum class PoseAngle {
    KNEE, LEFT_KNEE, RIGHT_KNEE, HIP, TRUNK_INCLINATION, SHANK_INCLINATION, ELBOW, BODY_ALIGNMENT
}

enum class MeasuredSide { LEFT, RIGHT }

/** Selected 2D angles from one accepted analyzer input. No landmark coordinates are retained. */
class PoseAngleSample internal constructor(
    val timestampMs: Long,
    angles: Map<PoseAngle, Double>,
    val side: MeasuredSide? = null,
    internal val depthAngle: PoseAngle? = null
) {
    val angles: Map<PoseAngle, Double> = Collections.unmodifiableMap(LinkedHashMap(angles))
}
