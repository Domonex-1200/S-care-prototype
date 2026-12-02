package com.scare.app.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.presentation.records.*
import com.scare.app.ui.components.*
import com.scare.app.ui.exercise.exerciseTitleResource
import com.scare.app.ui.theme.*

@Composable
internal fun AiCoachScreen(records: RecordsViewModel?, ai: AiFeedbackViewModel?, home: () -> Unit,
    exercises: () -> Unit, openRecords: () -> Unit, my: () -> Unit, modifier: Modifier = Modifier,
    initialRecordId: Long? = null) {
    var selection by rememberSaveable(initialRecordId) { mutableStateOf(initialRecordId) }
    BackHandler(onBack = home)
    DisposableEffect(records) {
        records?.enter()
        onDispose { records?.leave() }
    }
    val state = records?.state?.collectAsState()?.value
    val available = if (state?.status == RecordsLoadStatus.CONTENT) records.availableRecords else emptyList()
    val chosen = available.firstOrNull { it.id.toLongOrNull() == selection } ?: available.firstOrNull()
    val id = chosen?.id?.toLongOrNull()
    val detail = state?.detail?.takeIf { it.recordId == id }
    if (id != null && records != null) LaunchedEffect(records, id) { records.openDetail(id) }
    val bar: @Composable () -> Unit = {
        ScareBottomBar(ScareBottomTab.AiCoach, { when (it) {
            ScareBottomTab.Home -> home()
            ScareBottomTab.Exercise -> exercises()
            ScareBottomTab.Records -> openRecords()
            ScareBottomTab.My -> my()
            else -> Unit
        } }, enabledTabs = ScareBottomTab.entries.toSet())
    }
    RecordsPage(modifier, "ai_coach", bar) {
        Text("AI 코치", Modifier.testTag("ai_coach_title"), color = ScareText, style = ScareHeadingLarge)
        Text("날짜와 운동을 골라 자세 분석과 다음 운동의 팁을 확인하세요.", color = ScareTextMuted)
        when {
            chosen != null && id != null -> {
                val dates = available.map { it.date }.distinct()
                val dayRows = available.filter { it.date == chosen.date }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CoachPicker(chosen.date.toString(), "coach_date") {
                        dates.forEach { date ->
                            CoachPickerOption(date.toString()) { selection = available.first { it.date == date }.id.toLong() }
                        }
                    }
                    CoachPicker("${stringResource(exerciseTitleResource(chosen.exerciseType))} · ${chosen.timeLabel}", "coach_exercise") {
                        dayRows.forEach { row ->
                            CoachPickerOption("${stringResource(exerciseTitleResource(row.exerciseType))} · ${row.timeLabel}") {
                                selection = row.id.toLong()
                            }
                        }
                    }
                }
                if (detail?.status == RecordsLoadStatus.ERROR || detail?.status == RecordsLoadStatus.UNAUTHENTICATED) {
                    Text("측정값을 불러오지 못했어요.", color = ScareTextMuted)
                    TextButton(records!!::retryDetail) { Text("다시 불러오기") }
                }
                if (ai != null) key(id) { CoachRecordAnalysis(ai, id, detail?.record ?: chosen) }
                else if (detail?.record != null) Text("저장된 실적 ${performanceText(detail.record.performance)}", color = ScarePrimary)
            }
            state?.status == RecordsLoadStatus.LOADING -> CircularProgressIndicator(color = ScarePrimary)
            state?.status == RecordsLoadStatus.EMPTY -> {
                Text("아직 운동 기록이 없어요. 운동을 완료하고 코칭을 받아보세요.", color = ScareText)
                ScarePrimaryButton("운동 시작하기", exercises, Modifier.fillMaxWidth())
            }
            else -> {
                Text("운동 기록을 불러오지 못했어요.", color = ScareTextMuted)
                TextButton({ records?.refresh() }) { Text("다시 불러오기") }
            }
        }
    }
}

private class CoachPickerScope(private val close: () -> Unit) {
    @Composable
    fun CoachPickerOption(label: String, select: () -> Unit) {
        DropdownMenuItem(text = { Text(label) }, onClick = { close(); select() })
    }
}

@Composable
private fun CoachPicker(label: String, tag: String, options: @Composable CoachPickerScope.() -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, Modifier.heightIn(min = 48.dp).testTag(tag)) { Text("$label  ▾") }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            CoachPickerScope { expanded = false }.options()
        }
    }
}
