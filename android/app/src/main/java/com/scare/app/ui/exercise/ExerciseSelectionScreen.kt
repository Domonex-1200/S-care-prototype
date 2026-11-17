package com.scare.app.ui.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.components.ExerciseListCard
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.ui.theme.ScareBackground
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareHeadingLarge
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSpacing
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTextMuted

/** Product styling only: selection still delegates to the existing session navigation callback. */
@Composable
fun ExerciseSelectionScreen(onExerciseSelected: (ExerciseType) -> Unit, modifier: Modifier = Modifier,
    onHome: (() -> Unit)? = null, onMy: (() -> Unit)? = null, onOpenRecords: (() -> Unit)? = null) {
    Surface(modifier, color = ScareBackground) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 22.dp)) {
            // Header scrolls with the cards, so large fonts/short windows cannot consume the entire viewport.
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = ScareSpacing.Medium),
                verticalArrangement = Arrangement.spacedBy(ScareSpacing.Medium)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.exercise_selection_eyebrow), color = ScarePrimary,
                        style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp, fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.exercise_selection_title), color = ScareText,
                        style = ScareHeadingLarge.copy(fontSize = 26.sp, lineHeight = 36.4.sp))
                    Text(stringResource(R.string.exercise_selection_subtitle), color = ScareTextMuted, style = ScareCaption)
                }
                ExerciseType.entries.forEach { type ->
                    val (title, description, abbreviation) = when (type) {
                        ExerciseType.SQUAT -> Triple(R.string.exercise_squat_title, R.string.exercise_squat_description, "SQ")
                        ExerciseType.LUNGE -> Triple(R.string.exercise_lunge_title, R.string.exercise_lunge_description, "LU")
                        ExerciseType.PUSH_UP -> Triple(R.string.exercise_pushup_title, R.string.exercise_pushup_description, "PU")
                        ExerciseType.PLANK -> Triple(R.string.exercise_plank_title, R.string.exercise_plank_description, "PL")
                    }
                    ExerciseListCard(title = stringResource(title), description = stringResource(description),
                        abbreviation = abbreviation, onClick = { onExerciseSelected(type) },
                        modifier = Modifier.fillMaxWidth().testTag("exercise_card_${type.name}"))
                }
                Surface(Modifier.fillMaxWidth().heightIn(min = 62.dp).testTag("exercise_preparation_note"),
                    color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Control)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.exercise_selection_preparation_note), color = ScareText,
                            style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp))
                        Text(stringResource(R.string.exercise_selection_preparation_details), color = ScareTextMuted,
                            style = ScareCaption.copy(fontSize = 11.sp, lineHeight = 15.4.sp))
                    }
                }
            }
            // Only implemented root destinations are enabled; standalone callers may omit Home navigation.
            ScareBottomBar(selectedTab = ScareBottomTab.Exercise,
                onTabSelected = {
                    when (it) {
                        ScareBottomTab.Home -> onHome?.invoke()
                        ScareBottomTab.My -> onMy?.invoke()
                        ScareBottomTab.Records -> onOpenRecords?.invoke()
                        else -> Unit
                    }
                },
                enabledTabs = (if (onHome != null) setOf(ScareBottomTab.Home, ScareBottomTab.Exercise) else emptySet()) +
                    (if (onMy != null) setOf(ScareBottomTab.My) else emptySet()) +
                    (if (onOpenRecords != null) setOf(ScareBottomTab.Records) else emptySet()),
                modifier = Modifier.fillMaxWidth().testTag("exercise_selection_bottom_bar"),
                windowInsets = WindowInsets(0, 0, 0, 0))
        }
    }
}
