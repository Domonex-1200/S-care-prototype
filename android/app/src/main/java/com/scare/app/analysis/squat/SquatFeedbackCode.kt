package com.scare.app.analysis.squat

import com.scare.app.analysis.common.FeedbackCode

enum class SquatFeedbackCode(
    override val value: String
) : FeedbackCode {
    MOTION_NOT_VERIFIED("squat_motion_not_verified"),
    HEEL_LIFT("squat_heel_lift"),

    TOO_SHALLOW(
        value = "squat_too_shallow" // 충분히 내려가지 않음
    ),

    KNEE_INWARD(
        value = "squat_knee_inward" // 무릎이 과도하게 안쪽으로 무너짐
    ),

    EXCESSIVE_TRUNK_LEAN(
        value = "squat_excessive_trunk_lean" // 상체 기울기가 과도함
    ),

    ASYMMETRY(
        value = "squat_asymmetry" // 좌우 자세 차이가 큼
    )
}
