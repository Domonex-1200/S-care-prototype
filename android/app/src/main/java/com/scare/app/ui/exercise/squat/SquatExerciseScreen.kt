package com.scare.app.ui.exercise.squat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.analysis.common.CameraView
import com.scare.app.presentation.exercise.squat.SquatExerciseUiState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.exercise.live.ExerciseLiveContent
import com.scare.app.ui.exercise.live.repetitionLiveDisplay

/** Product presentation only; controller-recognized session values are the metric source. */
@Composable
fun SquatExerciseScreen(uiState: SquatExerciseUiState, onEvent: (WorkoutUserEvent) -> Unit,
    modifier: Modifier = Modifier, selectedView: CameraView? = null, cameraContent: @Composable (Modifier) -> Unit) {
    ExerciseLiveContent(stringResource(R.string.exercise_squat_title),
        repetitionLiveDisplay(uiState.session, uiState.trackingStatus, uiState.feedback, uiState.analysisTimestampMs, selectedView),
        onEvent, modifier, cameraContent)
}
