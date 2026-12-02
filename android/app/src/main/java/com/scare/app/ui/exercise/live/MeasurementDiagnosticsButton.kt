package com.scare.app.ui.exercise.live

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.scare.app.BuildConfig
import com.scare.app.analysis.common.CameraView
import com.scare.app.analysis.common.RepetitionRejection
import com.scare.app.pose.PoseLandmark
import com.scare.app.presentation.exercise.session.MeasurementIssue
import com.scare.app.presentation.exercise.session.RecoveryTrigger
import com.scare.app.presentation.exercise.session.TimingSummary
import com.scare.app.presentation.exercise.session.UnclassifiedMovement
import com.scare.app.presentation.exercise.session.WorkoutDiagnosticSnapshot
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.ui.theme.ScarePrimary
import java.util.Locale

internal val LocalWorkoutDiagnostics = staticCompositionLocalOf<(() -> WorkoutDiagnosticSnapshot?)?> { null }

@Composable
internal fun MeasurementDiagnosticsButton(snapshot: () -> WorkoutDiagnosticSnapshot?) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<String?>(null) }
    var accepted by remember { mutableStateOf<Int?>(null) }
    var observedAttempts by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    TextButton(onClick = {
        copied = false
        val measurement = snapshot()
        accepted = measurement?.acceptedRepetitions
        observedAttempts = ""
        report = measurement?.report() ?: "아직 수신한 운동 측정 정보가 없어요."
    }, modifier = Modifier.testTag("measurement_diagnostics")) {
        Text("측정 진단", color = ScarePrimary)
    }
    report?.let { text ->
        val comparison = accepted?.let { recorded -> observedAttempts.toIntOrNull()?.let { manual ->
            attemptComparison(manual, recorded)
        } }
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("측정 진단") },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(text, Modifier.testTag("measurement_diagnostics_report")) }
                    if (accepted != null) {
                        OutlinedTextField(
                            value = observedAttempts,
                            onValueChange = {
                                observedAttempts = it.filter { digit -> digit in '0'..'9' }.take(4)
                                copied = false
                            },
                            label = { Text("직접 센 시도 횟수 (선택)") },
                            modifier = Modifier.fillMaxWidth().testTag("measurement_manual_attempts"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                        comparison?.let { Text(it, Modifier.testTag("measurement_attempt_comparison")) }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { report = null }) { Text("닫기") }
            },
            confirmButton = {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("S-care 측정 진단",
                            if (comparison == null) text else "$text\n\n$comparison"))
                    copied = true
                }) { Text(if (copied) "복사됨" else "복사") }
            }
        )
    }
}

internal fun attemptComparison(manual: Int, recorded: Int): String = when {
    manual > recorded -> "직접 센 시도 ${manual}회 · 앱 인정 ${recorded}회 · 차이 ${manual - recorded}회"
    manual < recorded -> "직접 센 시도 ${manual}회 · 앱 인정 ${recorded}회 · 앱이 ${recorded - manual}회 더 셌어요"
    else -> "직접 센 시도와 앱 인정 횟수가 ${manual}회로 같아요"
}

internal fun WorkoutDiagnosticSnapshot.report(): String = buildString {
    appendLine("S-care ${BuildConfig.VERSION_NAME} · ${exercise.name}")
    if (!Build.MODEL.isNullOrBlank()) appendLine("${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
    appendLine("${progress.description()} · 방향 ${view?.description() ?: "확인 중"}")
    selectedView?.let { appendLine("선택한 방향 · ${it.description()}") }
    acceptedRepetitions?.let {
        appendLine("인정 횟수 ${it}회 · 기준에서 제외 ${rejections.values.sum()}회")
        appendLine("움직임은 보였지만 운동으로 분류되지 않음 ${unclassifiedMovements}회")
        appendLine("화면에서 확인하지 못한 시도는 직접 센 횟수로 비교할 수 있어요.")
    }
    acceptedHoldMs?.let { appendLine("인정 유지 시간 ${seconds(it)}초") }
    issue?.let { appendLine(it.description()) }
    if (unclearJoints.isNotEmpty())
        appendLine("확인이 필요한 관절 · ${unclearJoints.joinToString(", ") { it.description() }}")

    appendLine()
    timeToFirstMeasurementMs?.let { appendLine("첫 카메라 입력부터 측정 시작까지 ${seconds(it)}초") }
    appendLine("카메라 입력 ${captures}개 · 수신한 분석 응답 ${callbacks}개")
    appendLine("분석 결과 지연 ${callbackLag.description()}")
    appendLine("분석된 프레임 사이 간격 ${frameGap.description()}")
    if (frameGap.count > 0) appendLine("450ms를 넘긴 관측 간격 ${frameGap.over450Ms}개")
    issues.entries.sortedByDescending { it.value }.take(3).forEach { (reason, count) ->
        appendLine("${reason.description()} · 관측 ${count}개")
    }
    recoveries.forEach { (reason, count) -> appendLine("${reason.description()} · 재개 ${count}회") }
    rejections.forEach { (reason, count) -> appendLine("${reason.description()} · 제외 ${count}회") }

    if (events.isNotEmpty()) {
        appendLine()
        appendLine("최근 측정")
        events.forEach { event ->
            val detail = when {
                event.rejection != null -> event.rejection.description()
                event.recovery != null -> event.recovery.description()
                event.unclassifiedMovement == UnclassifiedMovement.JOINT_TRACKING_INCOMPLETE ->
                    "움직임을 확인했지만 필요한 관절 추적이 부족했어요"
                event.unclassifiedMovement == UnclassifiedMovement.EXERCISE_PHASE_UNCONFIRMED ->
                    "움직임을 확인했지만 운동의 시작 구간이 잡히지 않았어요"
                else -> "${event.acceptedRepetitions}회 인정"
            }
            val jointDetails = event.unclearJoints.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { it.description() }?.let { " · 확인 실패 $it" }.orEmpty()
            val direction = event.direction?.let { (from, to) -> " · ${from.description()} → ${to.description()}" }.orEmpty()
            appendLine("+${seconds(event.elapsedMs)}초 · $detail$direction$jointDetails")
        }
    }
    append("이 화면에는 측정 정보와 기기 모델만 표시돼요.")
}

private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.1f", ms / 1000.0)

private fun TimingSummary.description(): String =
    if (count == 0L) "데이터 대기 중" else "95%가 ${p95UpperMs}ms 이내 · 최대 ${maxMs}ms"

private fun CameraView.description() = when (this) {
    CameraView.FRONT -> "정면"
    CameraView.SIDE -> "측면"
    CameraView.OBLIQUE -> "반측면"
    CameraView.UNCONFIRMED -> "미확인"
    CameraView.MIXED -> "방향 혼합"
}

private fun WorkoutSessionProgress.description() = when (this) {
    WorkoutSessionProgress.READY, WorkoutSessionProgress.PREPARING -> "준비 중"
    WorkoutSessionProgress.MEASURING -> "측정 중"
    WorkoutSessionProgress.PAUSED -> "일시정지"
    WorkoutSessionProgress.RESTING -> "휴식 중"
    WorkoutSessionProgress.FINISHED -> "운동 종료"
    WorkoutSessionProgress.EXIT_CONFIRMING, WorkoutSessionProgress.DISCARD_CONFIRMING -> "종료 확인 중"
    WorkoutSessionProgress.SAVE_PENDING -> "기록 저장 중"
    WorkoutSessionProgress.SAVE_FAILED_AWAITING_CHOICE, WorkoutSessionProgress.CONTRACT_VIOLATION -> "상태 확인 필요"
}

private fun MeasurementIssue.description() = when (this) {
    MeasurementIssue.AWAITING_FRAME -> "첫 분석 응답을 기다리고 있어요"
    MeasurementIssue.CHECKING_DIRECTION -> "촬영 방향을 확인 중이에요"
    MeasurementIssue.DIRECTION_CONFLICT -> "운동에 필요한 방향을 확인하지 못해 측정을 보류했어요"
    MeasurementIssue.SIDE_VIEW_REQUIRED -> "측면 촬영이 필요해요"
    MeasurementIssue.NO_PERSON -> "화면에서 사람을 찾지 못했어요"
    MeasurementIssue.JOINTS_UNCLEAR -> "필요한 관절 위치가 불확실해요"
    MeasurementIssue.FOOT_SUPPORT_UNCLEAR -> "앉은 자세는 보이지만 양발의 지지점을 확인하고 있어요"
    MeasurementIssue.START_POSITION -> "운동 시작 자세를 확인 중이에요"
    MeasurementIssue.HOLD_POSITION -> "플랭크 유지 자세를 확인 중이에요"
}

private fun RecoveryTrigger.description() = when (this) {
    RecoveryTrigger.CAMERA_TIMEOUT -> "카메라 분석 응답 지연"
    RecoveryTrigger.DIRECTION_CHANGED -> "촬영 방향 변경"
    RecoveryTrigger.TRACKING_LOST -> "관절 추적이 계속 끊김"
    RecoveryTrigger.HOLD_LOST -> "플랭크 유지 자세가 계속 기준을 벗어남"
    RecoveryTrigger.ANALYSIS_SEQUENCE -> "분석 결과가 연속되지 않아 준비 상태로 돌아감"
}

private fun RepetitionRejection.description() = when (this) {
    RepetitionRejection.OBSERVATION_GAP -> "동작을 잇는 유효한 관절 관측이 부족했어요"
    RepetitionRejection.SUPPORT_MOVED -> "손이나 발이 같은 자리에 있는지 확인하지 못했어요"
    RepetitionRejection.DEPTH_OR_BEND -> "내려간 깊이나 관절 굽힘이 기준에 닿는 모습을 확인하지 못했어요"
    RepetitionRejection.BODY_ALIGNMENT -> "가슴과 골반이 함께 움직이는 구간을 확인하지 못했어요"
    RepetitionRejection.BODY_TRAVEL -> "가슴이나 골반이 충분히 내려간 동작을 확인하지 못했어요"
    RepetitionRejection.UNCONFIRMED_DEPTH -> "가장 낮은 자세가 한 프레임에만 잡혔어요"
    RepetitionRejection.TOO_FAST -> "한 회 동작으로 보기에는 관측 시간이 짧았어요"
    RepetitionRejection.RETURN_TRAVEL -> "시작 자세로 돌아오는 동작을 확인하지 못했어요"
}

private fun PoseLandmark.description(): String {
    val side = if (name.startsWith("LEFT_")) "왼쪽" else "오른쪽"
    val joint = when (name.substringAfter('_')) {
        "SHOULDER" -> "어깨"
        "ELBOW" -> "팔꿈치"
        "WRIST" -> "손목"
        "HIP" -> "골반"
        "KNEE" -> "무릎"
        "ANKLE" -> "발목"
        else -> return name
    }
    return "$side $joint"
}
