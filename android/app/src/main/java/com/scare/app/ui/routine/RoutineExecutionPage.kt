package com.scare.app.ui.routine

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.routine.millisecondsInput
import com.scare.app.routine.*
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*
import kotlin.math.roundToInt

@Composable
internal fun RoutineExecutionPage(execution: RoutineExecution?, onBack: () -> Unit, modifier: Modifier) {
    RoutineScaffold(R.string.routine_execution, onBack, modifier) {
        if (execution == null) {
            item { RoutineText(R.string.routine_execution_unavailable, Modifier.testTag("routine_execution_unavailable")) }
            return@RoutineScaffold
        }
        val progress = execution.progress
        item {
            RoutineCard {
                Text(execution.snapshot.name, color = ScareText, style = ScareHeadingLarge)
                RoutineSection(executionStatusLabel(execution.status))
                ExecutionMetric(R.string.routine_progress, progress.processedItems, progress.totalItems, progress.progressRatio, "routine_progress")
                ExecutionMetric(R.string.routine_achievement, progress.achievedItems, progress.totalItems, progress.achievementRatio, "routine_achievement")
            }
        }
        if (!execution.isTerminal) {
            item {
                RoutineCard {
                    val current = execution.currentSnapshotItem
                    val next = execution.nextItem?.let { next -> execution.snapshot.items.first { it.executionItemId == next.executionItemId } }
                    val none = stringResource(R.string.routine_no_item)
                    Text(stringResource(R.string.routine_current_item, current?.let { stringResource(exerciseTitleResource(it.exerciseType)) } ?: none),
                        Modifier.testTag("routine_current_item"), color = ScareText)
                    Text(stringResource(R.string.routine_next_item, next?.let { stringResource(exerciseTitleResource(it.exerciseType)) } ?: none),
                        Modifier.testTag("routine_next_item"), color = ScareTextMuted)
                    execution.restAfterPreviousMs?.let {
                        Text(stringResource(R.string.routine_execution_rest, millisecondsInput(it)), color = ScarePrimary)
                    }
                    if (execution.status == RoutineExecutionStatus.SUSPENDED) RoutineText(R.string.routine_resume_notice)
                    RoutineText(R.string.routine_run_unavailable)
                    when {
                        execution.status == RoutineExecutionStatus.SUSPENDED -> RoutineButton(R.string.routine_resume, "routine_resume", {}, false)
                        execution.awaitingFinish -> RoutineButton(R.string.routine_finish, "routine_finish", {}, false)
                        execution.currentItem?.openAttempt == null -> RoutineButton(
                            if (execution.isResting) R.string.routine_start_next else R.string.routine_run_item, "routine_start_item", {}, false)
                        else -> RoutineButton(R.string.routine_suspend, "routine_suspend", {}, false)
                    }
                }
            }
        }
        items(execution.snapshot.items, key = { it.executionItemId }) { item ->
            val status = execution.items[item.position - 1].status
            RoutineCard(Modifier.testTag("routine_execution_item_${item.position}")) {
                Text(stringResource(R.string.routine_position, item.position, stringResource(exerciseTitleResource(item.exerciseType))),
                    color = ScareText, style = ScareHeadingMedium)
                RoutineText(itemStatusLabel(status))
                Text(routineGoalText(item.goal), color = ScareTextMuted)
            }
        }
    }
}

@Composable
private fun ExecutionMetric(label: Int, count: Int, total: Int, ratio: Double, tag: String) {
    Text(stringResource(R.string.routine_progress_value, stringResource(label), count, total, (ratio * 100).roundToInt()),
        Modifier.testTag(tag), color = ScareText, style = ScareBody)
    LinearProgressIndicator(progress = { ratio.toFloat() }, modifier = Modifier.fillMaxWidth(),
        color = ScarePrimary, trackColor = ScareSurfaceRaised)
}

private fun executionStatusLabel(status: RoutineExecutionStatus): Int = when (status) {
    RoutineExecutionStatus.RUNNING -> R.string.routine_running
    RoutineExecutionStatus.SUSPENDED -> R.string.routine_suspended
    RoutineExecutionStatus.COMPLETED -> R.string.routine_completed
    RoutineExecutionStatus.PARTIALLY_COMPLETED -> R.string.routine_partially_completed
    RoutineExecutionStatus.ABORTED -> R.string.routine_aborted
}

private fun itemStatusLabel(status: RoutineItemStatus): Int = when (status) {
    RoutineItemStatus.WAITING -> R.string.routine_item_waiting
    RoutineItemStatus.IN_PROGRESS -> R.string.routine_item_running
    RoutineItemStatus.COMPLETED -> R.string.routine_item_completed
    RoutineItemStatus.SKIPPED -> R.string.routine_item_skipped
    RoutineItemStatus.PARTIAL -> R.string.routine_item_partial
}
