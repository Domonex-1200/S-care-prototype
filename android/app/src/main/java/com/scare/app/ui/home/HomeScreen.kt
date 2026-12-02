package com.scare.app.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.presentation.records.RecordsLoadStatus
import com.scare.app.presentation.records.RecordsViewModel
import com.scare.app.presentation.records.RecentWorkoutUiState
import com.scare.app.ui.records.performanceText
import com.scare.app.ui.theme.*

/** Home queries only the most recent saved session. */
@Composable
fun HomeScreen(onOpenExercises: () -> Unit, onExerciseSelected: (ExerciseType) -> Unit,
    modifier: Modifier = Modifier, onOpenMy: (() -> Unit)? = null, onOpenRecords: (() -> Unit)? = null,
    records: RecordsViewModel? = null, onOpenWorkout: ((Long) -> Unit)? = null) {
    val recent by produceState(RecentWorkoutUiState(), records) {
        value = records?.latestWorkout() ?: RecentWorkoutUiState(RecordsLoadStatus.EMPTY)
    }
    Surface(modifier, color = ScareBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = ScareSpacing.Medium).testTag("home_content"),
                verticalArrangement = Arrangement.spacedBy(ScareSpacing.Medium)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.home_eyebrow), color = ScarePrimary,
                        style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    Text(stringResource(R.string.home_title), color = ScareText,
                        style = ScareHeadingLarge.copy(fontSize = 26.sp, lineHeight = 36.4.sp))
                    Text(stringResource(R.string.home_subtitle), color = ScareTextMuted, style = ScareCaption)
                }
                Surface(Modifier.fillMaxWidth(), color = ScarePrimary, shape = RoundedCornerShape(ScareRadius.Card)) {
                    Column(Modifier.heightIn(min = 166.dp).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(stringResource(R.string.home_hero_eyebrow), color = ScareBackground,
                            style = ScareCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold))
                        Text(stringResource(R.string.home_hero_title), color = ScareBackground,
                            style = ScareHeadingMedium.copy(fontSize = 23.sp, lineHeight = 32.2.sp))
                        Text(stringResource(R.string.home_hero_body), color = ScareBackground,
                            style = ScareCaption.copy(fontSize = 11.sp))
                        // The Home specimen uses a dark capsule, unlike the primary full-width button.
                        Button(onClick = onOpenExercises, modifier = Modifier.heightIn(min = 48.dp)
                            .testTag("home_start_exercise"), shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ScareBackground, contentColor = ScareText)) {
                            Text(stringResource(R.string.home_start), style = ScareCaption.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }
                Text(stringResource(R.string.home_quick_title), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 17.sp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) 1 else 2
                    Column(verticalArrangement = Arrangement.spacedBy(ScareSpacing.Medium)) {
                        ExerciseType.entries.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { type ->
                                    HomeExerciseCard(type, { onExerciseSelected(type) }, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                Text(stringResource(R.string.home_recent_title), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 17.sp))
                val workout = recent.record
                if (workout != null) {
                    Surface(onClick = { workout.id.toLongOrNull()?.let { onOpenWorkout?.invoke(it) } },
                        enabled = onOpenWorkout != null, modifier = Modifier.fillMaxWidth().testTag("home_recent_record"),
                        color = ScareSurface, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(exerciseTitleResource(workout.exerciseType)), color = ScareText, style = ScareHeadingMedium)
                            Text("${workout.date} · ${performanceText(workout.performance)}", color = ScareTextMuted)
                        }
                    }
                } else {
                    Surface(Modifier.fillMaxWidth().testTag("home_recent_empty"), color = ScareSurface,
                        shape = RoundedCornerShape(ScareRadius.CompactCard)) {
                        Text(when (recent.status) {
                            RecordsLoadStatus.LOADING -> "최근 운동 기록을 불러오는 중이에요."
                            RecordsLoadStatus.EMPTY -> "아직 저장된 운동 기록이 없어요."
                            else -> "최근 운동 기록을 불러오지 못했어요."
                        }, modifier = Modifier.padding(16.dp), color = ScareText, style = ScareBody)
                    }
                }
            }
            ScareBottomBar(ScareBottomTab.Home,
                onTabSelected = {
                    when (it) {
                        ScareBottomTab.Exercise -> onOpenExercises()
                        ScareBottomTab.My -> onOpenMy?.invoke()
                        ScareBottomTab.Records -> onOpenRecords?.invoke()
                        else -> Unit
                    }
                },
                enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise) +
                    (if (onOpenMy != null) setOf(ScareBottomTab.My) else emptySet()) +
                    (if (onOpenRecords != null) setOf(ScareBottomTab.Records) else emptySet()),
                modifier = Modifier.fillMaxWidth().testTag("home_bottom_bar"),
                windowInsets = WindowInsets(0, 0, 0, 0))
        }
    }
}

/** Compact Home specimen, distinct from the larger description/abbreviation selection list card. */
@Composable
private fun HomeExerciseCard(type: ExerciseType, onClick: () -> Unit, modifier: Modifier) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 84.dp).testTag("home_exercise_" + type.name),
        color = ScareSurface, shape = RoundedCornerShape(ScareRadius.CompactCard)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(when (type) {
                ExerciseType.SQUAT -> R.string.home_squat_category
                ExerciseType.LUNGE -> R.string.home_lunge_category
                ExerciseType.PUSH_UP -> R.string.home_pushup_category
                ExerciseType.PLANK -> R.string.home_plank_category
            }), color = ScarePrimary, style = ScareCaption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold))
            Text(stringResource(exerciseTitleResource(type)), color = ScareText,
                style = ScareHeadingMedium.copy(fontSize = 17.sp, lineHeight = 23.8.sp))
            Text(stringResource(when(type) {
                ExerciseType.SQUAT, ExerciseType.LUNGE -> R.string.home_lower_description
                ExerciseType.PUSH_UP -> R.string.home_upper_description
                ExerciseType.PLANK -> R.string.home_core_description
            }), color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
        }
    }
}
