package com.scare.app.analysis.common

data class FrameAnalysisResult(
    val exerciseType: ExerciseType,
    val timestampMs: Long,
    val trackingStatus: PoseTrackingStatus,
    val phase: ExercisePhase?,
    val repetitionCount: Int?,
    val holdDurationMs: Long?,
    val feedback: List<PostureFeedback>
)