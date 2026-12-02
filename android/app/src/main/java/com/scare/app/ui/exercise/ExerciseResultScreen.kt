package com.scare.app.ui.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.scare.app.presentation.records.CompletedRecordSaveUiState
import com.scare.app.presentation.records.CompletedRecordSaveStatus
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.presentation.navigation.ExerciseResultSnapshot
import com.scare.app.presentation.navigation.ExerciseResultPerformance
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.components.WorkoutMetric
import com.scare.app.ui.exercise.live.formatSessionDuration
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareHeadingLarge
import com.scare.app.ui.theme.ScareHeadingMedium
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTextMuted

/** Immutable local metrics plus separately supplied server persistence state. */
@Composable
fun ExerciseResultScreen(result: ExerciseResultSnapshot, onDone: () -> Unit, modifier: Modifier = Modifier,
    saveState: CompletedRecordSaveUiState = CompletedRecordSaveUiState(CompletedRecordSaveStatus.UNAVAILABLE),
    onRetrySave: (() -> Unit)? = null, aiContent: @Composable () -> Unit = {},
    showMeasurements: Boolean = true, onOpenCoach: (() -> Unit)? = null) {
    Surface(modifier.testTag("exercise_result"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text(stringResource(R.string.exercise_result_title), color = ScareText, style = ScareHeadingLarge)
                Surface(Modifier.fillMaxWidth(), color = ScareSurface,
                    shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.heightIn(min = 155.dp).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(stringResource(R.string.exercise_result_complete), color = ScarePrimary,
                            style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                        Text(stringResource(R.string.exercise_result_finished), color = ScareText,
                            style = ScareHeadingLarge.copy(fontSize = 25.sp))
                        Text(stringResource(R.string.exercise_result_identity,
                            stringResource(exerciseTitleResource(result.exerciseType)), result.exerciseType.name),
                            Modifier.testTag("result_identity"), color = ScareText,
                            style = ScareCaption.copy(fontSize = 15.sp))
                    }
                }
                Text(stringResource(R.string.exercise_result_summary), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 17.sp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val performanceMetric = when (val performance = result.performance) {
                        is ExerciseResultPerformance.Repetitions -> Triple(
                            stringResource(R.string.exercise_result_repetitions, performance.count),
                            R.string.live_total_repetitions, "result_repetitions")
                        is ExerciseResultPerformance.Hold -> Triple(
                            stringResource(R.string.plank_result_hold, performance.durationMs / 1000),
                            R.string.plank_total_hold, "result_hold_duration")
                    }
                    val metrics = listOf(performanceMetric,
                        Triple(stringResource(R.string.exercise_result_sets, result.completedSets),
                            R.string.exercise_result_completed_sets, "result_sets"),
                        Triple(formatSessionDuration(result.durationMs), R.string.live_record_duration, "result_duration"))
                    if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) {
                        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                            metrics.forEach { (value, label, tag) ->
                                WorkoutMetric(value, stringResource(label), Modifier.fillMaxWidth().testTag(tag))
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            metrics.forEach { (value, label, tag) ->
                                WorkoutMetric(value, stringResource(label), Modifier.weight(1f).testTag(tag))
                            }
                        }
                    }
                }
                if (showMeasurements) ExercisePoseMeasurements(result)
                CompletedRecordSavePanel(saveState, onRetrySave)
                aiContent()
            }
            if (onOpenCoach != null) {
                androidx.compose.material3.TextButton(onOpenCoach, Modifier.align(Alignment.CenterHorizontally).testTag("result_open_coach")) {
                    Text("AI 코치에서 자세히 보기", color = ScarePrimary)
                }
            }
            ScarePrimaryButton(stringResource(R.string.exercise_result_done), onDone,
                Modifier.align(Alignment.CenterHorizontally).fillMaxWidth().testTag("exercise_result_done"),
                enabled = saveState.status in setOf(CompletedRecordSaveStatus.SAVED, CompletedRecordSaveStatus.UNAVAILABLE, CompletedRecordSaveStatus.INVALID_SUMMARY))
        }
    }
}
@Composable
private fun CompletedRecordSavePanel(state: CompletedRecordSaveUiState, onRetry: (() -> Unit)?) {
    val copy = when (state.status) {
        CompletedRecordSaveStatus.UNAVAILABLE -> R.string.exercise_result_local_title to R.string.exercise_result_local_body
        CompletedRecordSaveStatus.READY -> R.string.record_save_ready_title to R.string.record_save_ready_body
        CompletedRecordSaveStatus.SAVING -> R.string.record_save_pending_title to R.string.record_save_pending_body
        CompletedRecordSaveStatus.SAVED -> R.string.record_save_saved_title to R.string.record_save_saved_body
        CompletedRecordSaveStatus.REJECTED -> R.string.record_save_rejected_title to R.string.record_save_rejected_body
        CompletedRecordSaveStatus.OUTCOME_UNKNOWN -> R.string.record_save_unknown_title to R.string.record_save_unknown_body
        CompletedRecordSaveStatus.AUTH_REQUIRED -> R.string.record_save_auth_title to R.string.record_save_auth_body
        CompletedRecordSaveStatus.AUTH_CONTEXT_CHANGED -> R.string.record_save_account_title to R.string.record_save_account_body
        CompletedRecordSaveStatus.CONFLICT -> R.string.record_save_conflict_title to R.string.record_save_conflict_body
        CompletedRecordSaveStatus.INVALID_SUMMARY -> R.string.record_save_invalid_title to R.string.record_save_invalid_body
    }
    Column(Modifier.fillMaxWidth().testTag("result_record_save").semantics {
        liveRegion = LiveRegionMode.Polite
    }, verticalArrangement = Arrangement.spacedBy(11.dp)) {
        ExerciseInfoCard(stringResource(copy.first), stringResource(copy.second))
        if (state.canRetry && onRetry != null) {
            val label = when (state.status) {
                CompletedRecordSaveStatus.OUTCOME_UNKNOWN -> R.string.record_save_resolve
                CompletedRecordSaveStatus.READY -> R.string.record_save_submit
                else -> R.string.record_save_retry
            }
            ScarePrimaryButton(stringResource(label), onRetry,
                Modifier.fillMaxWidth().testTag("result_record_save_retry"))
        }
    }
}
