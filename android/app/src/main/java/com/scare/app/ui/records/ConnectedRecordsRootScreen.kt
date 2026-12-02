package com.scare.app.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.scare.app.R
import com.scare.app.presentation.records.*
import com.scare.app.ui.components.*
import com.scare.app.ui.theme.ScarePrimary

@Composable
internal fun ConnectedRecordsRootScreen(viewModel: RecordsViewModel, onHome: () -> Unit,
    onExercises: () -> Unit, onMy: () -> Unit, modifier: Modifier, aiFeedback: AiFeedbackViewModel? = null, onOpenAnalysis: ((Long) -> Unit)? = null) {
    val state by viewModel.state.collectAsState()
    DisposableEffect(viewModel) {
        viewModel.enter()
        onDispose { viewModel.leave() }
    }
    var weekly by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var exercise by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<com.scare.app.analysis.common.ExerciseType?>(null) }
    val detail = state.detail
    val back = { if (detail != null) viewModel.closeDetail() else onHome() }
    BackHandler(onBack = back)
    val bar: @Composable () -> Unit = {
        ScareBottomBar(ScareBottomTab.Records, { tab ->
            when (tab) {
                ScareBottomTab.Home -> onHome()
                ScareBottomTab.Exercise -> onExercises()
                ScareBottomTab.My -> onMy()
                else -> Unit
            }
        }, enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.Records, ScareBottomTab.My),
            modifier = Modifier.fillMaxWidth().testTag("records_bottom_bar"), windowInsets = WindowInsets(0, 0, 0, 0))
    }
    if (detail != null) {
        if (detail.status == RecordsLoadStatus.CONTENT && detail.record != null) {
            RecordDetailScreen(detail.record, back, modifier, aiContent = {
                if (aiFeedback != null) AiFeedbackPanel(aiFeedback, detail.recordId)
            }, showEmptyLegacyCoaching = aiFeedback == null)
        } else ReadStatusPage(detail.status, true, back, viewModel::retryDetail, modifier)
        return
    }
    when (state.status) {
        RecordsLoadStatus.CONTENT -> {
            val date = state.calendar.selectedDate
            val today = java.time.LocalDate.now()
            val rows = viewModel.availableRecords
            val period = remember(state.calendar, rows, today, weekly, exercise) { recordPeriod(rows, date, today, weekly, exercise) }
            val navigate: (String) -> Unit = { value ->
                value.toLongOrNull()?.let { id -> if (onOpenAnalysis != null) onOpenAnalysis(id) else viewModel.openDetail(id) }
            }
            RecordsCalendarScreen(state.calendar,
                { viewModel.changeMonth(-1) }, { viewModel.changeMonth(1) }, viewModel::selectDate,
                navigate, null, modifier, bar, viewModel::refresh,
                showMonth = !weekly || expanded, showWeeklyLink = false,
                recordsOverride = state.calendar.selectedRecords.filter { exercise == null || it.exerciseType == exercise },
                periodContent = {
                    RecordPeriodPicker(weekly, expanded, date, rows.map { it.date }.toSet(),
                        { weekly = it; expanded = false }, { expanded = !expanded }, viewModel::selectPeriodDate)
                    RecordPeriodCharts(period, exercise, { exercise = it }, viewModel::selectPeriodDate, navigate)
                })
        }
        RecordsLoadStatus.EMPTY -> RecordsEmptyScreen(onHome, onExercises, modifier, bar, viewModel::refresh)
        else -> ReadStatusPage(state.status, false, onHome, viewModel::refresh, modifier, bar)
    }
}

@Composable
private fun ReadStatusPage(status: RecordsLoadStatus, detail: Boolean, onBack: () -> Unit,
    onRetry: () -> Unit, modifier: Modifier, bottomBar: (@Composable () -> Unit)? = null) {
    val tag = if (detail) "record_detail_" else "records_"
    RecordsPage(modifier, tag + status.name.lowercase(), bottomBar) {
        RecordsHeading(stringResource(if (detail) R.string.records_detail_title else R.string.records_title), onBack)
        if (status == RecordsLoadStatus.LOADING) {
            CircularProgressIndicator(color = ScarePrimary)
            Text(stringResource(R.string.records_loading), color = ScarePrimary)
        } else {
            Text(stringResource(if (status == RecordsLoadStatus.UNAUTHENTICATED)
                R.string.records_auth_required else R.string.records_read_error), color = ScarePrimary)
            ScarePrimaryButton(stringResource(R.string.records_read_retry), onRetry,
                Modifier.fillMaxWidth().testTag(tag + "retry"))
        }
    }
}
