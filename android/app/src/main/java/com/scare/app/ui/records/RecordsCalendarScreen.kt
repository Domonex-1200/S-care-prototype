package com.scare.app.ui.records

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*
import java.time.LocalDate

@Composable
fun RecordsCalendarScreen(state: RecordsCalendarUiState, onPreviousMonth: () -> Unit, onNextMonth: () -> Unit,
    onDateSelected: (LocalDate) -> Unit, onRecordSelected: (String) -> Unit, onOpenWeeklyAnalysis: (() -> Unit)?,
    modifier: Modifier = Modifier, bottomBar: (@Composable () -> Unit)? = null, onRefresh: (() -> Unit)? = null,
    showMonth: Boolean = true, showWeeklyLink: Boolean = true,
    recordsOverride: List<WorkoutRecordUiModel>? = null, periodContent: (@Composable () -> Unit)? = null) {
    RecordsPage(modifier, "records_calendar", bottomBar) {
        if (onRefresh != null) TextButton(onRefresh, Modifier.testTag("records_refresh")) {
            Text(stringResource(R.string.records_refresh), color = ScarePrimary)
        }
        RecordsTitle(stringResource(R.string.records_eyebrow), stringResource(R.string.records_calendar_title),
            stringResource(R.string.records_calendar_subtitle))
        if (showMonth) Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RecordsRangeHeader(stringResource(R.string.records_month, state.month.year, state.month.monthValue),
                    R.string.records_previous_month, R.string.records_next_month, onPreviousMonth, onNextMonth)
                Row(Modifier.fillMaxWidth()) {
                    stringResource(R.string.records_weekdays).split(",").forEach { day ->
                        Box(Modifier.weight(1f).heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                            Text(day, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                        }
                    }
                }
                val first = state.month.atDay(1)
                val offset = first.dayOfWeek.value - 1
                val cellCount = ((offset + state.month.lengthOfMonth() + 6) / 7) * 7
                Column(Modifier.selectableGroup()) {
                    (0 until cellCount).chunked(7).forEach { week ->
                        Row(Modifier.fillMaxWidth()) {
                            week.forEach { index ->
                                val day = index - offset + 1
                                if (day !in 1..state.month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                                else {
                                    val date = state.month.atDay(day)
                                    val selected = date == state.selectedDate
                                    val hasRecord = date in state.workoutDates
                                    val description = stringResource(R.string.records_date_description, date.year, date.monthValue, day)
                                    val marker = stringResource(R.string.records_date_has_record)
                                    Column(Modifier.weight(1f).heightIn(min = 48.dp)
                                        .testTag("records_date_$date").clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) ScarePrimary else ScareSurface, RoundedCornerShape(12.dp))
                                        .selectable(selected, role = Role.RadioButton, onClick = { onDateSelected(date) })
                                        .semantics { contentDescription = description; if (hasRecord) stateDescription = marker }
                                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center) {
                                        Text(day.toString(), color = if (selected) ScareBackground else ScareText,
                                            style = ScareCaption.copy(fontSize = 11.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal))
                                        if (hasRecord) Image(painterResource(R.drawable.records_workout_dot), null,
                                            Modifier.size(4.dp).testTag("records_dot_$date"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        periodContent?.invoke()
        if (periodContent == null) RecordsMetrics(buildList {
            add(stringResource(R.string.records_repetitions, state.summary.workouts) to stringResource(R.string.records_month_workouts))
            state.summary.completedSets?.let {
                add(stringResource(R.string.records_sets, it) to stringResource(R.string.records_completed_sets))
            }
            add(stringResource(R.string.records_kinds, state.summary.exerciseKinds) to stringResource(R.string.records_exercise_kinds))
        })
        RecordsSection(stringResource(R.string.records_selected_date, recordDateLabel(state.selectedDate)))
        val selectedRecords = recordsOverride ?: state.selectedRecords
        if (selectedRecords.isEmpty()) Text(stringResource(R.string.records_date_empty), color = ScareTextMuted, style = ScareCaption)
        selectedRecords.forEach { record ->
            Surface(onClick = { onRecordSelected(record.id) }, modifier = Modifier.fillMaxWidth()
                .heightIn(min = 72.dp).testTag("record_card_${record.id}"), color = ScareSurface,
                shape = RoundedCornerShape(ScareRadius.Card)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(stringResource(exerciseTitleResource(record.exerciseType)), color = ScareText,
                            style = ScareHeadingMedium.copy(fontSize = 16.sp))
                        if (periodContent != null) Text("AI 코치에서 분석 보기", color = ScarePrimary, style = ScareCaption)
                        Text(record.timeLabel, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                        Text(if (record.completedSets != null && record.statusLabel != null)
                            stringResource(R.string.records_card_summary, record.completedSets,
                                performanceText(record.performance), record.statusLabel)
                            else performanceText(record.performance), color = ScarePrimary, style = ScareCaption)
                    }
                    Text("›", Modifier.padding(start = 8.dp).clearAndSetSemantics {}, color = ScarePrimary, fontSize = 24.sp)
                }
            }
        }
        if (showWeeklyLink) ScarePrimaryButton(stringResource(R.string.records_weekly_cta), { onOpenWeeklyAnalysis?.invoke() },
            Modifier.fillMaxWidth().testTag("records_open_weekly"), enabled = onOpenWeeklyAnalysis != null)
    }
}

@Composable
internal fun RecordsRangeHeader(label: String, previousDescription: Int, nextDescription: Int,
    onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val previous = stringResource(previousDescription)
        val next = stringResource(nextDescription)
        IconButton(onPrevious, Modifier.size(48.dp).semantics { contentDescription = previous }) {
            Text("‹", Modifier.clearAndSetSemantics {}, color = ScareTextMuted, fontSize = 24.sp)
        }
        Text(label, Modifier.weight(1f), color = ScareText, style = ScareCaption.copy(fontSize = 15.sp,
            fontWeight = FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onNext, Modifier.size(48.dp).semantics { contentDescription = next }) {
            Text("›", Modifier.clearAndSetSemantics {}, color = ScareTextMuted, fontSize = 24.sp)
        }
    }
}