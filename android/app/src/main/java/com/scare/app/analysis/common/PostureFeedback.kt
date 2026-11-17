package com.scare.app.analysis.common

data class PostureFeedback(
    val code: FeedbackCode,
    val severity: FeedbackSeverity,
    val target: BodyPart?
)