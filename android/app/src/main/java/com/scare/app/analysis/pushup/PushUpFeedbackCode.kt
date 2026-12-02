package com.scare.app.analysis.pushup

import com.scare.app.analysis.common.FeedbackCode

enum class PushUpFeedbackCode(
    override val value: String
) : FeedbackCode {
    INSUFFICIENT_DEPTH("PUSHUP_INSUFFICIENT_DEPTH"),
    BODY_MISALIGNMENT("PUSHUP_BODY_MISALIGNMENT"),
    MOTION_NOT_VERIFIED("PUSHUP_MOTION_NOT_VERIFIED")
}
