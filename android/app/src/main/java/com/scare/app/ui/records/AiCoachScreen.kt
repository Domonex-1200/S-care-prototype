package com.scare.app.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.records.*
import com.scare.app.ui.components.*
import com.scare.app.ui.theme.*

@Composable
internal fun AiCoachScreen(records: RecordsViewModel?, ai: AiFeedbackViewModel?, home: () -> Unit,
    exercises: () -> Unit, openRecords: () -> Unit, my: () -> Unit, modifier: Modifier = Modifier) {
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    BackHandler { if (selected != null) selected = null else home() }
    DisposableEffect(records, ai) {
        records?.enter()
        onDispose { records?.leave(); ai?.leave() }
    }
    val state = records?.state?.collectAsState()?.value
    val available = if (state?.status == RecordsLoadStatus.CONTENT) records.availableRecords else emptyList()
    val chosen = selected?.takeIf { id -> available.any { it.id.toLongOrNull() == id } }
    Surface(modifier.fillMaxSize().testTag("ai_coach"), color = ScareBackground) {
        Column(Modifier.safeDrawingPadding()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { Text("AI 코치", Modifier.testTag("ai_coach_title"), color = ScareText, style = ScareHeadingLarge) }
                item { Text("운동 기록을 선택하면 측정값을 바탕으로 나에게 맞는 코칭을 받을 수 있어요.", color = ScareTextMuted) }
                if (chosen != null && ai != null) {
                    item { TextButton({ selected = null }) { Text("‹ 다른 운동 기록 선택") } }
                    item { AiFeedbackPanel(ai, chosen) }
                } else when (state?.status) {
                    RecordsLoadStatus.LOADING -> item { CircularProgressIndicator(color = ScarePrimary) }
                    RecordsLoadStatus.CONTENT -> items(available, key = { it.id }) { record ->
                        val name = when (record.exerciseType) {
                            ExerciseType.SQUAT -> "스쿼트"; ExerciseType.LUNGE -> "런지"
                            ExerciseType.PUSH_UP -> "푸시업"; ExerciseType.PLANK -> "플랭크"
                        }
                        OutlinedButton({ selected = record.id.toLongOrNull() }, Modifier.fillMaxWidth().testTag("ai_coach_record_${record.id}")) {
                            Text("${record.date}  $name · ${record.timeLabel}", color = ScareText)
                        }
                    }
                    RecordsLoadStatus.EMPTY -> item {
                        Text("아직 운동 기록이 없어요. 첫 운동을 완료하고 코칭을 받아보세요.", color = ScareText)
                        ScarePrimaryButton("운동 시작하기", exercises, Modifier.fillMaxWidth())
                    }
                    else -> item {
                        Text("운동 기록을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.", color = ScareTextMuted)
                        TextButton({ records?.refresh() }) { Text("다시 불러오기") }
                    }
                }
            }
            ScareBottomBar(ScareBottomTab.AiCoach, { when (it) {
                ScareBottomTab.Home -> home(); ScareBottomTab.Exercise -> exercises()
                ScareBottomTab.Records -> openRecords(); ScareBottomTab.My -> my(); else -> Unit
            } }, enabledTabs = ScareBottomTab.entries.toSet())
        }
    }
}
