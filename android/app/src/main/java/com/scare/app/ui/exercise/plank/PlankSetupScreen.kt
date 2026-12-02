package com.scare.app.ui.exercise.plank

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.exercise.exerciseCameraGuideResource
import com.scare.app.ui.exercise.exerciseCameraViewsResource
import com.scare.app.presentation.navigation.PlankSetupDraft
import com.scare.app.ui.components.GoalStepper
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.ExerciseInfoCard
import com.scare.app.ui.exercise.ExercisePageHeading
import com.scare.app.ui.exercise.WorkoutCameraSideIndicator
import com.scare.app.ui.theme.*

@Composable
fun PlankSetupScreen(draft: PlankSetupDraft, onHoldChange: (String) -> Unit, onSetsChange: (String) -> Unit,
    onAdjustHold: (Int) -> Unit, onAdjustSets: (Int) -> Unit, onBack: () -> Unit,
    onStart: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.testTag("plank_setup"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ExercisePageHeading(stringResource(R.string.exercise_setup_title), onBack)
            Text(stringResource(R.string.exercise_plank_title), color = ScareText, style = ScareHeadingLarge)
            Text(stringResource(R.string.plank_setup_body), color = ScareTextMuted, style = ScareCaption)
            val invalid = stringResource(R.string.exercise_goal_invalid_integer)
            GoalStepper(stringResource(R.string.plank_goal_hold), draft.holdSeconds, stringResource(R.string.live_seconds),
                onHoldChange, { onAdjustHold(1) }, { onAdjustHold(-1) }, Modifier.fillMaxWidth(),
                decrementEnabled = draft.adjustHold(-1) != draft, incrementEnabled = draft.adjustHold(1) != draft,
                errorText = if (draft.secondsValue == null) invalid else null)
            GoalStepper(stringResource(R.string.exercise_goal_sets), draft.sets, stringResource(R.string.exercise_set_unit),
                onSetsChange, { onAdjustSets(1) }, { onAdjustSets(-1) }, Modifier.fillMaxWidth(),
                decrementEnabled = draft.adjustSets(-1) != draft, incrementEnabled = draft.adjustSets(1) != draft,
                errorText = if (draft.setsValue == null) invalid else null)
            if (draft.hasProductOverflow) Text(stringResource(R.string.exercise_goal_overflow),
                Modifier.testTag("plank_goal_overflow"), color = ScareError, style = ScareCaption)
            ExerciseInfoCard(stringResource(R.string.plank_camera_title), stringResource(exerciseCameraViewsResource(ExerciseType.PLANK)),
                stringResource(exerciseCameraGuideResource(ExerciseType.PLANK)))
            WorkoutCameraSideIndicator()
            ScarePrimaryButton(stringResource(R.string.plank_start), onStart,
                Modifier.fillMaxWidth().testTag("plank_setup_start"), enabled = draft.isValid)
        }
    }
}
