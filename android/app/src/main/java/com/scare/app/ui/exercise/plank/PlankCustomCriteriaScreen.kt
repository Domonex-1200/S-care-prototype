package com.scare.app.ui.exercise.plank

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.ExerciseInfoCard
import com.scare.app.ui.exercise.ExercisePageHeading
import com.scare.app.ui.theme.*

/** Read-only Figma preview until sensitivity-to-threshold mapping is agreed. Never applies fake values. */
@Composable
fun PlankCustomCriteriaScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.testTag("plank_custom"), color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ExercisePageHeading(stringResource(R.string.plank_custom_title), onBack)
            Text(stringResource(R.string.plank_custom_eyebrow), color = ScarePrimary, style = ScareCaption)
            Text(stringResource(R.string.plank_preset_custom), color = ScareText, style = ScareHeadingLarge)
            Text(stringResource(R.string.plank_custom_body), color = ScareTextMuted, style = ScareCaption)
            ExerciseInfoCard(stringResource(R.string.plank_custom_notice_title), stringResource(R.string.plank_custom_unavailable), warning = true)
            val unavailable = stringResource(R.string.plank_custom_unavailable)
            listOf(R.string.plank_criteria_hip, R.string.plank_criteria_body_alignment,
                R.string.plank_criteria_shoulder, R.string.plank_criteria_reminder).forEachIndexed { index, title ->
                Surface(Modifier.fillMaxWidth().heightIn(min = 82.dp).semantics {
                    disabled(); stateDescription = unavailable
                }, color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(title), color = ScareText, style = ScareBody)
                        Text(stringResource(R.string.plank_criteria_medium), color = ScarePrimary, style = ScareCaption)
                        Image(painterResource(R.drawable.plank_sensitivity), null, Modifier.fillMaxWidth().height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(if (index == 3) R.string.plank_criteria_low else R.string.plank_criteria_wide),
                                color = ScareTextMuted, style = ScareCaption)
                            Text(stringResource(if (index == 3) R.string.plank_criteria_high else R.string.plank_criteria_narrow),
                                color = ScareTextMuted, style = ScareCaption)
                        }
                    }
                }
            }
            ExerciseInfoCard(stringResource(R.string.plank_tts_title), stringResource(R.string.plank_tts_unavailable))
            ScarePrimaryButton(stringResource(R.string.plank_custom_reset), {}, Modifier.fillMaxWidth(), enabled = false)
            ScarePrimaryButton(stringResource(R.string.plank_custom_apply), {},
                Modifier.fillMaxWidth().testTag("plank_custom_apply"), enabled = false)
        }
    }
}