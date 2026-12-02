package com.scare.app.analysis.plank

import com.scare.app.analysis.common.FeedbackCode

enum class PlankFeedbackCode(
    override val value: String
) : FeedbackCode {
    ELBOW_ANGLE("PLANK_ELBOW_ANGLE"),
    ELBOW_ALIGNMENT("PLANK_ELBOW_ALIGNMENT"),
    BODY_MISALIGNMENT("PLANK_BODY_MISALIGNMENT"),
    KNEE_BENT("PLANK_KNEE_BENT"),
    POSITION_NOT_HORIZONTAL("PLANK_POSITION_NOT_HORIZONTAL")
}
