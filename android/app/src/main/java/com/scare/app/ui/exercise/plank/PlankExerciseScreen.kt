package com.scare.app.ui.exercise.plank

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.exercise.plank.PlankExerciseUiState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.exercise.live.ExerciseLiveContent
import com.scare.app.ui.exercise.live.plankLiveDisplay

/** Plank stays separate from repetition goals; only accepted runtime hold is displayed. */
@Composable
fun PlankExerciseScreen(uiState: PlankExerciseUiState, onEvent: (WorkoutUserEvent) -> Unit,
    modifier: Modifier = Modifier, cameraContent: @Composable (Modifier) -> Unit) {
    ExerciseLiveContent(stringResource(R.string.exercise_plank_title),
        plankLiveDisplay(uiState.session, uiState.trackingStatus, uiState.feedback, uiState.analysisTimestampMs),
        onEvent, modifier, cameraContent)
}
