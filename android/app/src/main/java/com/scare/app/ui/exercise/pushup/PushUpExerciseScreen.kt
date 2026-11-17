package com.scare.app.ui.exercise.pushup

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.exercise.pushup.PushUpExerciseUiState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.exercise.live.ExerciseLiveContent
import com.scare.app.ui.exercise.live.repetitionLiveDisplay

/** Product presentation only; controller-recognized session values are the metric source. */
@Composable
fun PushUpExerciseScreen(uiState: PushUpExerciseUiState, onEvent: (WorkoutUserEvent) -> Unit,
    modifier: Modifier = Modifier, cameraContent: @Composable (Modifier) -> Unit) {
    ExerciseLiveContent(stringResource(R.string.exercise_pushup_title),
        repetitionLiveDisplay(uiState.session, uiState.trackingStatus, uiState.feedback, uiState.analysisTimestampMs),
        onEvent, modifier, cameraContent)
}
