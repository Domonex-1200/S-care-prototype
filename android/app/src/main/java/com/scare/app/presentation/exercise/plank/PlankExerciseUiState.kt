package com.scare.app.presentation.exercise.plank

import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.analysis.plank.PlankPhase

data class PlankExerciseUiState(
    val trackingStatus: PoseTrackingStatus? = null,
    val phase: PlankPhase? = null,
    /** Session-accepted duration, never the analyzer lifetime raw value. */
    val holdDurationMs: Long = 0,
    val feedback: List<PostureFeedback> = emptyList(),
    val session: PlankSessionState? = null,
    /** Original accepted analysis timestamp; clock refresh/user events never advance it. */
    val analysisTimestampMs: Long? = null
)
