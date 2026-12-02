package com.scare.app.ui.exercise

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.RepetitionGoalDraft
import com.scare.app.ui.components.GoalStepper
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*

/** Pre-session input only. Runtime creation and START belong to the navigation integration. */
@Composable
fun ExerciseGoalSetupScreen(exerciseType: ExerciseType, draft: RepetitionGoalDraft,
    onRepetitionsChange: (String) -> Unit, onSetsChange: (String) -> Unit,
    onAdjustRepetitions: (Int) -> Unit, onAdjustSets: (Int) -> Unit,
    onBack: () -> Unit, onStart: () -> Unit, modifier: Modifier = Modifier) {
    require(exerciseType != ExerciseType.PLANK)
    val invalid = stringResource(R.string.exercise_goal_invalid_integer)
    Surface(modifier, color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ExercisePageHeading(stringResource(R.string.exercise_setup_title), onBack)
            Text(stringResource(R.string.exercise_setup_subtitle, stringResource(exerciseTitleResource(exerciseType))),
                color = ScareTextMuted, style = ScareCaption)
            Surface(color = ScareSurface, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
                Column(Modifier.fillMaxWidth().heightIn(min = 83.dp).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.exercise_goal_label, exerciseType.name), color = ScarePrimary,
                        style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    Text(stringResource(exerciseTitleResource(exerciseType)), color = ScareText,
                        style = ScareHeadingMedium.copy(fontSize = 23.sp))
                }
            }
            GoalStepper(stringResource(R.string.exercise_goal_repetitions), draft.repetitions,
                stringResource(R.string.exercise_repetition_unit), onRepetitionsChange,
                { onAdjustRepetitions(1) }, { onAdjustRepetitions(-1) }, Modifier.fillMaxWidth(),
                decrementEnabled = draft.canAdjustRepetitions(-1), incrementEnabled = draft.canAdjustRepetitions(1),
                errorText = if (draft.repetitionsValue == null) invalid else null)
            GoalStepper(stringResource(R.string.exercise_goal_sets), draft.sets, stringResource(R.string.exercise_set_unit),
                onSetsChange, { onAdjustSets(1) }, { onAdjustSets(-1) }, Modifier.fillMaxWidth(),
                decrementEnabled = draft.canAdjustSets(-1), incrementEnabled = draft.canAdjustSets(1),
                errorText = if (draft.setsValue == null) invalid else null)
            if (draft.hasProductOverflow) Text(stringResource(R.string.exercise_goal_overflow), color = ScareError,
                style = ScareCaption, modifier = Modifier.testTag("exercise_goal_product_error"))
            ExerciseInfoCard(stringResource(R.string.exercise_setup_camera_title),
                stringResource(exerciseCameraViewsResource(exerciseType)), stringResource(exerciseCameraGuideResource(exerciseType)))
            WorkoutCameraSideIndicator()
            ScarePrimaryButton(stringResource(R.string.exercise_start), onStart,
                Modifier.fillMaxWidth().testTag("exercise_goal_start"), enabled = draft.isValid)
        }
    }
}

@Composable
internal fun WorkoutCameraSideIndicator() {
    FilterChip(selected = true, onClick = {}, enabled = false,
        label = { Text(stringResource(R.string.camera_mode_side_only), Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("workout_camera_side_only"))
}
