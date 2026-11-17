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
    onExercises: () -> Unit, onMy: () -> Unit, modifier: Modifier, aiFeedback: AiFeedbackViewModel? = null) {
    val state by viewModel.state.collectAsState()
    DisposableEffect(viewModel) {
        viewModel.enter()
        onDispose { viewModel.leave() }
    }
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
        RecordsLoadStatus.CONTENT -> RecordsCalendarScreen(state.calendar,
            { viewModel.changeMonth(-1) }, { viewModel.changeMonth(1) }, viewModel::selectDate,
            { it.toLongOrNull()?.let(viewModel::openDetail) }, null, modifier, bar, viewModel::refresh)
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
