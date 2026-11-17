package com.scare.app.ui.exercise.plank

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.exercise.exerciseCameraGuideResource
import com.scare.app.presentation.navigation.PlankSetupDraft
import com.scare.app.ui.components.GoalStepper
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.ExerciseInfoCard
import com.scare.app.ui.exercise.ExercisePageHeading
import com.scare.app.ui.theme.*

@Composable
fun PlankSetupScreen(draft: PlankSetupDraft, onHoldChange: (String) -> Unit, onSetsChange: (String) -> Unit,
    onAdjustHold: (Int) -> Unit, onAdjustSets: (Int) -> Unit, onBack: () -> Unit, onCustom: () -> Unit,
    onStart: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.testTag("plank_setup"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ExercisePageHeading(stringResource(R.string.exercise_setup_title), onBack)
            Text(stringResource(R.string.plank_setup_eyebrow), color = ScarePrimary, style = ScareCaption)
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
            Text(stringResource(R.string.plank_goal_storage_limit), color = if (draft.isValid) ScareTextMuted else ScareError,
                style = ScareCaption)
            if (draft.hasProductOverflow) Text(stringResource(R.string.exercise_goal_overflow),
                Modifier.testTag("plank_goal_overflow"), color = ScareError, style = ScareCaption)
            Text(stringResource(R.string.plank_criteria_title), color = ScareText, style = ScareHeadingMedium.copy(fontSize = 17.sp))
            Text(stringResource(R.string.plank_criteria_body), color = ScareTextMuted, style = ScareCaption)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PlankPresetRow(R.string.plank_preset_easy, R.string.plank_preset_unavailable, false, false, {})
                PlankPresetRow(R.string.plank_preset_default, R.string.plank_preset_default_body, true, true, {})
                PlankPresetRow(R.string.plank_preset_strict, R.string.plank_preset_unavailable, false, false, {})
                PlankPresetRow(R.string.plank_preset_custom, R.string.plank_custom_preview, false, true, onCustom)
            }
            Button(onCustom, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("plank_open_custom"),
                colors = ButtonDefaults.buttonColors(containerColor = ScareSurfaceRaised, contentColor = ScareText),
                shape = RoundedCornerShape(ScareRadius.Control)) { Text(stringResource(R.string.plank_custom_open)) }
            ExerciseInfoCard(stringResource(R.string.plank_camera_title), stringResource(exerciseCameraGuideResource(ExerciseType.PLANK)),
                stringResource(R.string.exercise_setup_camera_detail))
            ScarePrimaryButton(stringResource(R.string.plank_start), onStart,
                Modifier.fillMaxWidth().testTag("plank_setup_start"), enabled = draft.isValid)
        }
    }
}

@Composable
private fun PlankPresetRow(title: Int, body: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(selected, enabled = enabled,
        role = Role.RadioButton, onClick = onClick), color = if (selected) ScareSurfaceRaised else ScareSurface,
        shape = RoundedCornerShape(ScareRadius.Card)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(title), color = if (selected) ScarePrimary else if (enabled) ScareText else ScareTextMuted,
                    style = ScareBody)
                Text(stringResource(body), color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
            }
            Image(painterResource(if (selected) R.drawable.plank_preset_on else R.drawable.plank_preset_off), null, Modifier.size(20.dp))
        }
    }
}