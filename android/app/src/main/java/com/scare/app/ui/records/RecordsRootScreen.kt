package com.scare.app.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.ui.components.ScareBottomBar
import com.scare.app.ui.components.ScareBottomTab
import com.scare.app.ui.components.ScarePrimaryButton
import com.scare.app.ui.theme.*
import java.time.LocalDate

/** Production uses the read owner; optional snapshots preserve standalone UI hosts and fixtures. */
@Composable
fun RecordsRootScreen(onHome: () -> Unit, onExercises: () -> Unit, onMy: () -> Unit,
    modifier: Modifier = Modifier, calendar: RecordsCalendarUiState? = null,
    weekly: WeeklyAnalysisUiState? = null, onPreviousMonth: () -> Unit = {}, onNextMonth: () -> Unit = {},
    onDateSelected: (LocalDate) -> Unit = {}, onPreviousWeek: () -> Unit = {}, onNextWeek: () -> Unit = {},
    onExerciseFilterSelected: (ExerciseType?) -> Unit = {},
    records: com.scare.app.presentation.records.RecordsViewModel? = null,
    aiFeedback: com.scare.app.presentation.records.AiFeedbackViewModel? = null, onOpenAnalysis: ((Long) -> Unit)? = null) {
    if (records != null) {
        ConnectedRecordsRootScreen(records, onHome, onExercises, onMy, modifier, aiFeedback, onOpenAnalysis)
        return
    }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var showWeekly by rememberSaveable { mutableStateOf(false) }
    val detail = calendar?.selectedRecords?.find { it.id == detailId }
    val nested = detail != null || showWeekly && weekly != null
    val back: () -> Unit = { if (nested) { detailId = null; showWeekly = false } else onHome() }
    BackHandler(onBack = back)
    when {
        detail != null -> RecordDetailScreen(detail, back, modifier)
        showWeekly && weekly != null -> WeeklyAnalysisScreen(weekly, back, onPreviousWeek, onNextWeek,
            onExerciseFilterSelected, modifier)
        else -> {
            val bar: @Composable () -> Unit = {
                ScareBottomBar(ScareBottomTab.Records, { tab -> when (tab) {
                    ScareBottomTab.Home -> onHome()
                    ScareBottomTab.Exercise -> onExercises()
                    ScareBottomTab.My -> onMy()
                    else -> Unit
                } }, enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise,
                    ScareBottomTab.Records, ScareBottomTab.My),
                    modifier = Modifier.fillMaxWidth().testTag("records_bottom_bar"), windowInsets = WindowInsets(0, 0, 0, 0))
            }
            if (calendar == null) RecordsEmptyScreen(onHome, onExercises, modifier, bar)
            else RecordsCalendarScreen(calendar, onPreviousMonth, onNextMonth, onDateSelected,
                { detailId = it }, if (weekly != null) ({ showWeekly = true }) else null, modifier, bar)
        }
    }
}

@Composable
fun RecordsEmptyScreen(onBack: () -> Unit, onStartExercise: () -> Unit,
    modifier: Modifier = Modifier, bottomBar: (@Composable () -> Unit)? = null, onRefresh: (() -> Unit)? = null) {
    RecordsPage(modifier, "records_empty", bottomBar) {
        RecordsHeading(stringResource(R.string.records_title), onBack)
        RecordsTitle(stringResource(R.string.records_empty_eyebrow), stringResource(R.string.records_empty_title),
            stringResource(R.string.records_empty_body))
        Surface(Modifier.fillMaxWidth(), color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Card)) {
            Column(Modifier.heightIn(min = 250.dp).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                Text("▤", Modifier.clearAndSetSemantics {}, color = ScarePrimary, fontSize = 40.sp)
                Text(stringResource(R.string.records_empty_card_title), color = ScareText,
                    style = ScareHeadingMedium.copy(fontSize = 18.sp), textAlign = TextAlign.Center)
                Text(stringResource(R.string.records_empty_card_body), color = ScareTextMuted,
                    style = ScareCaption, textAlign = TextAlign.Center)
            }
        }
        if (onRefresh != null) ScarePrimaryButton(stringResource(R.string.records_refresh), onRefresh,
            Modifier.fillMaxWidth().testTag("records_refresh"))
        ScarePrimaryButton(stringResource(R.string.records_start), onStartExercise,
            Modifier.fillMaxWidth().testTag("records_start"))
    }
}