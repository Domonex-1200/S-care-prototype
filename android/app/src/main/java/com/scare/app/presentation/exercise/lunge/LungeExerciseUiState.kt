package com.scare.app.presentation.exercise.lunge

import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.common.PostureFeedback
import com.scare.app.analysis.lunge.LungePhase
import com.scare.app.session.WorkoutSessionState

data class LungeExerciseUiState(
    val trackingStatus: PoseTrackingStatus? = null,
    val phase: LungePhase? = null,
    val repetitionCount: Int = 0,
    val feedback: List<PostureFeedback> = emptyList(),
    val session: WorkoutSessionState? = null,
    /** Original accepted analysis timestamp; clock refresh/user events never advance it. */
    val analysisTimestampMs: Long? = null
)
