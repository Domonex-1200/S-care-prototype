package com.scare.app.analysis.lunge

import com.scare.app.analysis.common.FeedbackCode

enum class LungeFeedbackCode(
    override val value: String
) : FeedbackCode {
    INSUFFICIENT_DEPTH("LUNGE_INSUFFICIENT_DEPTH"),
    EXCESSIVE_FORWARD_LEAN("LUNGE_EXCESSIVE_FORWARD_LEAN"),
    MOTION_NOT_VERIFIED("LUNGE_MOTION_NOT_VERIFIED")
}
