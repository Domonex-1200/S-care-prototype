package com.scare.app.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun WeeklyAnalysisScreen(state: WeeklyAnalysisUiState, onBack: () -> Unit, onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit, onExerciseFilterSelected: (ExerciseType?) -> Unit, modifier: Modifier = Modifier) {
    RecordsPage(modifier, "records_weekly") {
        RecordsHeading(stringResource(R.string.records_weekly_title), onBack)
        RecordsTitle(stringResource(R.string.records_weekly_eyebrow), stringResource(R.string.records_weekly_heading),
            stringResource(R.string.records_weekly_subtitle))
        Surface(color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
            RecordsRangeHeader(stringResource(R.string.records_week_range,
                state.weekStart.format(DateTimeFormatter.ofPattern("MM.dd", Locale.KOREAN)),
                state.weekStart.plusDays(6).format(DateTimeFormatter.ofPattern("MM.dd", Locale.KOREAN))),
                R.string.records_previous_week, R.string.records_next_week, onPreviousWeek, onNextWeek)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .testTag("records_filters"), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            (listOf<ExerciseType?>(null) + ExerciseType.entries).forEach { type ->
                val selected = type == state.selectedExercise
                val label = if (type == null) stringResource(R.string.records_filter_all) else stringResource(exerciseTitleResource(type))
                Box(Modifier.heightIn(min = 48.dp).widthIn(min = 54.dp)
                    .clip(RoundedCornerShape(ScareRadius.Control))
                    .background(if (selected) ScarePrimary else ScareSurfaceRaised)
                    .selectable(selected, role = Role.RadioButton, onClick = { onExerciseFilterSelected(type) })
                    .testTag("records_filter_${type?.name ?: "ALL"}").padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center) {
                    Text(label, color = if (selected) ScareBackground else ScareText, style = ScareCaption)
                }
            }
        }
        RecordsMetrics(listOf(stringResource(R.string.records_repetitions, state.workouts) to stringResource(R.string.records_workouts),
            stringResource(R.string.records_sets, state.completedSets) to stringResource(R.string.records_total_sets),
            stringResource(R.string.records_repetitions, state.totalRepetitions) to stringResource(R.string.records_total_repetitions)))
        Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RecordsSection(stringResource(R.string.records_ratio_title))
                Text(stringResource(R.string.records_ratio_body), color = ScareTextMuted,
                    style = ScareCaption.copy(fontSize = 11.sp))
                val large = LocalDensity.current.fontScale > 1.3f
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("records_chart"),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    state.dailyRatios.forEach { day ->
                        val percent = day.normalRatio?.let { stringResource(R.string.records_percent, (it * 100).roundToInt()) }
                            ?: stringResource(R.string.records_no_ratio)
                        val weekday = day.date.format(DateTimeFormatter.ofPattern("E", Locale.KOREAN))
                        Column(Modifier.width(if (large) 64.dp else 38.dp).testTag("records_ratio_${day.date}")
                            .semantics(mergeDescendants = true) { contentDescription = "$weekday $percent" },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(percent, color = ScareText, style = ScareCaption.copy(fontSize = 11.sp))
                            Box(Modifier.width(16.dp).height(74.dp).background(ScareSurfaceRaised, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.BottomCenter) {
                                if (day.normalRatio != null && day.normalRatio > 0f) Box(Modifier.fillMaxWidth()
                                    .fillMaxHeight(day.normalRatio).background(ScarePrimary, RoundedCornerShape(8.dp)))
                            }
                            Text(weekday, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                        }
                    }
                }
            }
        }
        state.movements?.let { movements ->
            Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RecordsSection(stringResource(R.string.records_movement_summary))
                    val normal = movements.normalRatio ?: 0f
                    listOf(Triple(R.string.records_normal_short, movements.normalCount, normal),
                        Triple(R.string.records_abnormal_short, movements.abnormalCount,
                            if (movements.normalRatio == null) 0f else 1f - normal)).forEachIndexed { index, (label, count, ratio) ->
                        val description = stringResource(R.string.records_movement_count, stringResource(label), count)
                        @Composable fun RatioBar(modifier: Modifier) {
                            Box(modifier.height(8.dp).background(ScareSurfaceRaised, RoundedCornerShape(4.dp))) {
                                if (ratio > 0f) Box(Modifier.fillMaxWidth(ratio).height(8.dp)
                                    .background(if (index == 0) ScareSuccess else ScareError, RoundedCornerShape(4.dp)))
                            }
                        }
                        if (LocalDensity.current.fontScale > 1.3f) {
                            Column(Modifier.clearAndSetSemantics { contentDescription = description },
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(description, color = ScareText, style = ScareCaption)
                                RatioBar(Modifier.fillMaxWidth())
                            }
                        } else Row(Modifier.fillMaxWidth().heightIn(min = 22.dp)
                            .clearAndSetSemantics { contentDescription = description },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(label), Modifier.width(42.dp), color = ScareText,
                                style = ScareCaption.copy(fontSize = 11.sp))
                            RatioBar(Modifier.weight(1f))
                            Text(stringResource(R.string.records_repetitions, count), color = ScareText,
                                style = ScareCaption.copy(fontSize = 11.sp))
                        }
                    }
                }
            }
        }
        state.coaching?.let { RecordsNote(stringResource(R.string.records_coaching), it) }
    }
}