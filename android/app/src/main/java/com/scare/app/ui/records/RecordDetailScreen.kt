package com.scare.app.ui.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.exercise.RepetitionAngleDetails
import com.scare.app.ui.exercise.HoldAngleDetails
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.exercise.live.formatSessionDuration
import com.scare.app.ui.theme.*

@Composable
fun RecordDetailScreen(record: WorkoutRecordUiModel, onBack: () -> Unit, modifier: Modifier = Modifier, aiContent: @Composable () -> Unit = {}, showEmptyLegacyCoaching: Boolean = true) {
    RecordsPage(modifier, "records_detail") {
        RecordsHeading(stringResource(R.string.records_detail_title), onBack)
        RecordsTitle(stringResource(R.string.records_detail_eyebrow, record.exerciseType.name),
            stringResource(exerciseTitleResource(record.exerciseType)),
            record.statusLabel?.let {
                stringResource(R.string.records_detail_date, recordDateLabel(record.date), record.timeLabel, it)
            } ?: stringResource(R.string.records_detail_timestamp, record.date.toString(), record.timeLabel))
        if (record.isDemo) Text("예시 운동 기록", color = ScareWarning, style = ScareCaption)
        RecordsMetrics(buildList {
            record.score?.let {
                add(stringResource(R.string.records_detail_score_value, it) to stringResource(R.string.records_detail_score))
            }
            record.completedSets?.let {
                add(stringResource(R.string.records_sets, it) to stringResource(R.string.records_performed_sets))
            }
            add(performanceText(record.performance) to stringResource(
                if (record.exerciseType == ExerciseType.PLANK) R.string.records_total_hold else R.string.records_total_performed))
            add(formatSessionDuration(record.durationMs) to stringResource(R.string.records_duration))
        }, highlightFirst = record.score != null)
        record.movements?.let { RecordsMovementSummary(it) }

        HorizontalDivider(color = ScareDivider)
        RecordsSection(stringResource(R.string.records_detail_set_analysis))
        if (record.sets.isEmpty()) {
            Text(stringResource(R.string.records_detail_no_sets), Modifier.testTag("records_detail_no_sets"),
                color = ScareTextMuted, style = ScareCaption)
        } else {
            var expandedSet by rememberSaveable(record.id) { mutableStateOf<Int?>(null) }
            record.sets.forEach { set ->
                RecordSetCard(record.id, set, expandedSet == set.number) {
                    expandedSet = if (expandedSet == set.number) null else set.number
                }
            }
        }

        HorizontalDivider(color = ScareDivider)
        RecordCoaching(record, showEmptyLegacyCoaching)
        aiContent()
        ScarePrimaryButton(stringResource(R.string.records_back_to_list), onBack, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RecordSetCard(recordId: String, set: RecordSetUiModel, expanded: Boolean, onToggle: () -> Unit) {
    val canExpand = set.repetitions.isNotEmpty() || set.holdMeasurement != null
    val description = stringResource(if (expanded) R.string.records_detail_expanded else R.string.records_detail_collapsed)
    val toggle = if (canExpand) Modifier
        .clickable(role = Role.Button, onClick = onToggle)
        .semantics { stateDescription = description }
        .testTag("records_set_toggle_${set.number}")
    else Modifier
    Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
        Column {
            BoxWithConstraints(toggle.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp)) {
                @Composable fun SetLabel(modifier: Modifier = Modifier) {
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.records_set_number, set.number), color = ScarePrimary,
                            style = ScareCaption.copy(fontWeight = FontWeight.Bold))
                        if (set.normalCount != null && set.abnormalCount != null) {
                            Text(stringResource(R.string.records_set_movements, set.normalCount, set.abnormalCount),
                                color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
                        }
                    }
                }
                @Composable fun SetPerformance() {
                    Row(horizontalArrangement = Arrangement.spacedBy(ScareSpacing.Small),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(performanceText(set.performance, includeTarget = true), color = ScareText,
                            style = ScareHeadingMedium.copy(fontSize = 16.sp))
                        set.score?.let {
                            Text(stringResource(R.string.records_detail_score_value, it), color = ScarePrimary,
                                style = ScareCaption)
                        }
                        if (canExpand) Text(if (expanded) "⌃" else "⌄", color = ScareTextMuted, style = ScareCaption)
                    }
                }
                if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SetLabel()
                        SetPerformance()
                    }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SetLabel(Modifier.weight(1f))
                    SetPerformance()
                }
            }
            if (expanded && canExpand) {
                HorizontalDivider(color = ScareDivider)
                if (set.repetitions.isNotEmpty()) RecordRepetitions(recordId, set)
                set.holdMeasurement?.let {
                    Column(Modifier.padding(14.dp)) { HoldAngleDetails(it) }
                }
            }
        }
    }
}

@Composable
private fun RecordRepetitions(recordId: String, set: RecordSetUiModel) {
    val initial = set.repetitions.firstOrNull { !it.issue.isNullOrBlank() } ?: set.repetitions.first()
    var selectedNumber by rememberSaveable(recordId, set.number) { mutableStateOf(initial.number) }
    val selected = set.repetitions.firstOrNull { it.number == selectedNumber } ?: initial
    Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
            set.repetitions.forEach { rep ->
                val needsReview = !rep.issue.isNullOrBlank()
                val issueState = stringResource(R.string.records_detail_rep_needs_review)
                FilterChip(selected.number == rep.number, { selectedNumber = rep.number },
                    label = { Text(stringResource(R.string.records_repetitions, rep.number)) },
                    modifier = Modifier.sizeIn(minWidth = ScareDimensions.MinimumTouchTarget,
                        minHeight = ScareDimensions.MinimumTouchTarget)
                        .testTag("records_rep_${set.number}_${rep.number}")
                        .semantics { if (needsReview) stateDescription = issueState },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = if (needsReview) ScareWarning.copy(alpha = 0.12f) else ScareSurfaceRaised,
                        labelColor = if (needsReview) ScareWarning else ScareText,
                        selectedContainerColor = if (needsReview) ScareWarning.copy(alpha = 0.24f)
                            else ScarePrimary.copy(alpha = 0.15f),
                        selectedLabelColor = if (needsReview) ScareWarning else ScarePrimary
                    ))
            }
        }
        Text(stringResource(R.string.records_detail_selected_rep, set.number, selected.number), color = ScareText,
            style = ScareHeadingMedium)
        selected.issue?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = ScareWarning, style = ScareCaption)
        }
        selected.measurement?.let { RepetitionAngleDetails(it) }
        if (selected.issue.isNullOrBlank() && selected.measurement == null) {
            Text(stringResource(R.string.records_detail_no_repetition), color = ScareTextMuted, style = ScareCaption)
        }
    }
}

@Composable
private fun RecordCoaching(record: WorkoutRecordUiModel, showEmpty: Boolean = true) {
    val coaching = record.coaching
    val notes = listOf(
        R.string.records_detail_strengths to coaching?.strengths,
        R.string.records_detail_improvements to (coaching?.improvements ?: record.commonError),
        R.string.records_detail_set_trends to coaching?.setTrends,
        R.string.records_detail_next_exercise to (coaching?.nextExercise ?: record.feedback),
        R.string.records_detail_ai_summary to coaching?.aiSummary,
        R.string.records_server_feedback to record.feedbackCodes?.takeIf { it.isNotEmpty() }?.joinToString(", ")
    ).filter { !it.second.isNullOrBlank() }
    if (notes.isEmpty() && !showEmpty) return
    RecordsSection(stringResource(R.string.records_detail_coaching))
    if (notes.isEmpty()) {
        Text(stringResource(R.string.records_detail_no_feedback), Modifier.testTag("records_detail_no_feedback"),
            color = ScareTextMuted, style = ScareCaption)
    } else {
        notes.forEach { (title, text) -> RecordsNote(stringResource(title), checkNotNull(text)) }
    }
}
