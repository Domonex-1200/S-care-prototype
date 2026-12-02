package com.scare.app.ui.exercise.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.ui.components.*
import com.scare.app.ui.theme.*
import com.scare.app.camera.CameraToolbar
import com.scare.app.camera.CameraToolbarState
import com.scare.app.camera.LocalCameraToolbar

/** Live resources are scoped here. Runtime and camera input contracts remain caller-owned. */
@Composable
internal fun ExerciseLiveContent(name: String, display: LiveDisplay, onEvent: (WorkoutUserEvent) -> Unit,
    modifier: Modifier = Modifier, cameraContent: @Composable (Modifier) -> Unit) {
    val rest = rememberSetRest(display, onEvent)
    val voice = rememberLiveVoice(display.copy(restSeconds = rest?.seconds, restPaused = rest?.paused == true,
        restTotalSeconds = rest?.options?.seconds, restAutomaticStart = rest?.options?.automaticStart == true))
    val cameraToolbar = remember { CameraToolbarState() }
    val camera = display.mode == LiveScreenMode.CAMERA
    val readiness = display.readiness
    val readinessColor = when (readiness?.level) {
        com.scare.app.session.CameraReadiness.READY -> if (display.progress == WorkoutSessionProgress.MEASURING) ScareSuccess else Color(0xFF51A8FF)
        com.scare.app.session.CameraReadiness.ADJUST -> ScareWarning
        com.scare.app.session.CameraReadiness.MISSING -> androidx.compose.ui.graphics.Color(0xFFFF5964)
        else -> ScareTextMuted
    }
    Surface(modifier, color = ScareBackground) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val accessibleFallback = maxHeight < 650.dp || maxWidth < 350.dp || LocalDensity.current.fontScale > 1.3f
            val scrollLayout = accessibleFallback || !camera
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize()
                .then(if (scrollLayout) Modifier.verticalScroll(scroll) else Modifier)
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("exercise_live_content"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveHeader(name, display, voice, accessibleFallback)
                if (camera) {
                    CameraToolbar(cameraToolbar.actions, Modifier.fillMaxWidth(), stacked = accessibleFallback)
                    val cameraDescription = stringResource(R.string.live_v2_camera_description)
                    Box(Modifier.fillMaxWidth()
                        .then(if (accessibleFallback) Modifier.height(280.dp) else Modifier.weight(1f))
                        .clip(RoundedCornerShape(18.dp))
                        .background(ScareCameraBackground).border(4.dp, readinessColor, RoundedCornerShape(18.dp))
                        .testTag("live_camera").semantics { contentDescription = cameraDescription }) {
                        CompositionLocalProvider(LocalCameraToolbar provides cameraToolbar) {
                            cameraContent(Modifier.fillMaxSize())
                        }
                        // Preparation leaves centered permission/error controls entirely unobstructed.
                        if (display.showsCurrentAnalysis && !accessibleFallback) {
                            Column(Modifier.align(Alignment.BottomCenter).padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                display.plankTimer?.let {
                                    Surface(color = ScareSurfaceRaised, shape = RoundedCornerShape(16.dp)) {
                                        Text(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag("live_plank_timer"),
                                            color = ScarePrimary, style = ScareHeadingMedium.copy(fontSize = 24.sp))
                                    }
                                }
                                Surface(color = ScareSurface, shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                                    Text(stringResource(display.feedback.firstOrNull()?.message ?: display.message),
                                        Modifier.padding(10.dp), textAlign = TextAlign.Center, color = ScareText,
                                        style = ScareCaption.copy(fontSize = 11.sp))
                                }
                            }
                        }
                    }
                    if (readiness != null) Text(
                        when {
                            display.progress == WorkoutSessionProgress.MEASURING &&
                                readiness.level != com.scare.app.session.CameraReadiness.READY ->
                                "관절을 다시 확인하고 있어요."
                            readiness.level == com.scare.app.session.CameraReadiness.MISSING -> "몸이 보이지 않아요. 카메라 안으로 들어와 주세요."
                            readiness.level == com.scare.app.session.CameraReadiness.ADJUST -> "몸과 필요한 관절이 보이도록 시작 자세를 맞춰 주세요."
                            display.progress == WorkoutSessionProgress.PREPARING -> "준비 완료 · ${readiness.remainingSeconds ?: 0}초 후 ${if (readiness.recovering) "측정 재개" else "운동 시작"}"
                            else -> "측정 중 · 카메라 인식이 안정적이에요."
                        }, Modifier.testTag("live_camera_readiness"), color = readinessColor, style = ScareCaption)
                } else {
                    LiveStatePanel(display, onEvent, accessibleFallback, rest)
                }
                val hasCoaching = camera || display.progress == WorkoutSessionProgress.PAUSED ||
                    display.progress == WorkoutSessionProgress.RESTING
                if (hasCoaching || display.cameraGuidance != null) CoachingCard(display, voice, accessibleFallback)
                LiveMetrics(display.primaryMetrics.ifEmpty { display.metrics.take(3) }, accessibleFallback)
                if (camera) LiveControls(display.controls, onEvent, horizontal = !accessibleFallback)
                if (!camera && rest == null) Text(stringResource(if (display.progress == WorkoutSessionProgress.RESTING) R.string.live_v2_rest_helper
                    else if (display.plankTimer != null) R.string.live_v2_plank_helper else R.string.live_v2_helper),
                    Modifier.fillMaxWidth().testTag("live_helper"), color = ScareTextMuted,
                    style = ScareCaption.copy(fontSize = 9.sp, lineHeight = 13.sp))
            }
        }
    }
}

@Composable
private fun LiveHeader(name: String, display: LiveDisplay, voice: LiveVoice, fallback: Boolean) {
    val diagnostics = LocalWorkoutDiagnostics.current
    val status = when {
        display.showsCurrentAnalysis && display.feedback.isNotEmpty() -> R.string.live_v2_correction
        display.showsCurrentAnalysis -> R.string.live_v2_analyzing
        display.progress == WorkoutSessionProgress.RESTING -> R.string.live_v2_rest
        else -> display.status
    }
    val title: @Composable () -> Unit = {
        Column {
            Text(stringResource(R.string.live_eyebrow), color = ScarePrimary, style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
            Text(name, color = ScareText, style = ScareHeadingMedium.copy(fontSize = 23.sp, lineHeight = 32.sp))
        }
    }
    val voiceChip: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val chipWidth = (112.dp * LocalDensity.current.fontScale)
                .coerceAtMost((maxWidth - 64.dp).coerceAtLeast(0.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiveChip(stringResource(voice.header),
                    if (voice.enabled && voice.state != SpeechEngineState.UNAVAILABLE) ScareSuccess else ScareTextMuted,
                    Modifier.width(chipWidth).testTag("live_voice_status"), singleLine = true)
                val description = stringResource(R.string.live_voice_toggle)
                Switch(checked = voice.enabled, onCheckedChange = voice.onEnabledChange, enabled = voice.loaded,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("live_voice_toggle")
                        .semantics { contentDescription = description },
                    colors = SwitchDefaults.colors(checkedThumbColor = ScareBackground, checkedTrackColor = ScarePrimary))
            }
        }
    }
    val statusChip: @Composable () -> Unit = {
        LiveChip(stringResource(status), display.tone.contentColor(), Modifier.testTag("live_status"))
    }
    if (fallback) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title()
        voiceChip()
        statusChip()
        if (diagnostics != null) MeasurementDiagnosticsButton(diagnostics)
    }
    else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) { title(); statusChip() }
        if (diagnostics == null) voiceChip()
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { voiceChip() }
            MeasurementDiagnosticsButton(diagnostics)
        }
    }
}

@Composable
private fun LiveChip(label: String, color: Color, modifier: Modifier = Modifier, singleLine: Boolean = false) {
    Surface(modifier.semantics(mergeDescendants = true) {}, color = ScareSurfaceRaised, shape = RoundedCornerShape(15.dp)) {
        Row(Modifier.heightIn(min = 30.dp).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(7.dp).background(color, CircleShape).clearAndSetSemantics {})
            Text(label, color = color, maxLines = if (singleLine) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun LiveStatePanel(display: LiveDisplay, onEvent: (WorkoutUserEvent) -> Unit, fallback: Boolean, timer: SetRestControls?) {
    val paused = display.progress == WorkoutSessionProgress.PAUSED
    val rest = display.progress == WorkoutSessionProgress.RESTING
    Surface(Modifier.fillMaxWidth().heightIn(min = if (fallback) 0.dp else 330.dp).testTag("live_state_panel"),
        color = ScareCameraBackground, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            LiveChip(if (rest) stringResource(R.string.live_v2_set_complete, display.completedSetCount)
                else stringResource(display.status), if (rest) ScarePrimary else ScareWarning)
            Text(if (paused) "Ⅱ" else if (rest) "✓" else "■", Modifier.clearAndSetSemantics {},
                color = if (rest) ScarePrimary else ScareWarning, fontSize = 28.sp)
            Text(stringResource(if (paused) R.string.live_v2_pause_title else if (rest) R.string.live_v2_rest_title else display.title),
                color = ScareText, textAlign = TextAlign.Center,
                style = ScareHeadingMedium.copy(fontSize = 18.sp, lineHeight = 25.sp))
            Text(stringResource(if (paused && display.plankTimer == null) R.string.live_v2_pause_body
                else if (paused) R.string.live_v2_pause_plank_body else display.message),
                color = ScareTextMuted, textAlign = TextAlign.Center,
                style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
            if (timer != null) {
                Text(when {
                    timer.seconds == 0 -> "휴식 완료 · 다음 세트 시작을 눌러 주세요"
                    timer.paused -> "휴식 일시정지 · ${timer.seconds}초"
                    timer.options.automaticStart && timer.seconds <= 5 -> "다음 세트 준비까지 ${timer.seconds}초"
                    else -> "휴식 · ${timer.seconds}초 남음"
                },
                    color = ScarePrimary, style = ScareHeadingMedium, modifier = Modifier.testTag("live_rest_timer"))
                if (timer.seconds > 0) OutlinedButton(timer.toggle, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("live_rest_pause")) {
                    Text(if (timer.paused) "휴식 타이머 재개" else "휴식 일시정지")
                }
            }
            LiveControls(display.controls, onEvent, horizontal = false)
        }
    }
}

@Composable
private fun CoachingCard(display: LiveDisplay, voice: LiveVoice, fallback: Boolean) {
    val camera = display.mode == LiveScreenMode.CAMERA
    val paused = display.progress == WorkoutSessionProgress.PAUSED
    val rest = display.progress == WorkoutSessionProgress.RESTING
    val first = display.feedback.firstOrNull()
    val headline = first?.message ?: when {
        paused -> R.string.live_v2_pause_coaching
        rest -> R.string.live_v2_rest_coaching
        display.showsCurrentAnalysis -> R.string.live_measuring_body
        else -> display.title
    }
    Surface(Modifier.fillMaxWidth().heightIn(min = if (camera) 0.dp else 72.dp)
        .testTag(if (display.showsCurrentAnalysis) "live_current_analysis" else "live_session_notice"),
        color = ScareSurfaceRaised, shape = RoundedCornerShape(18.dp)) {
        Column {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(headline), color = first?.tone?.contentColor() ?: display.tone.contentColor(),
                        style = ScareCaption.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold))
                    if (!camera) Text(stringResource(if (paused) R.string.live_v2_pause_detail else if (rest) display.message
                        else if (display.showsCurrentAnalysis) R.string.live_v2_coaching_detail else display.message),
                        color = ScareTextMuted, style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
                    if (fallback) display.feedback.drop(1).forEach {
                        Text(stringResource(it.message), color = it.tone.contentColor(), style = ScareCaption)
                    }
                }
                if (!camera) Surface(Modifier.widthIn(min = 60.dp).testTag("live_tts_status").semantics(mergeDescendants = true) {},
                    color = ScareSurface, shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.live_v2_tts), color = display.tone.contentColor(),
                            style = ScareCaption.copy(fontSize = 10.sp))
                        Text(stringResource(voice.detail), color = ScareTextMuted, style = ScareCaption.copy(fontSize = 9.sp))
                    }
                }
            }
            display.cameraGuidance?.let { guide ->
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 9.dp)
                    .testTag("live_camera_guidance"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(guide.status), Modifier.testTag("live_tracking_guidance"),
                        color = ScarePrimary, style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
                    guide.view?.let { Text(stringResource(it), Modifier.testTag("live_camera_view"),
                        color = ScareText, style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp)) }
                    Text(stringResource(guide.instruction), Modifier.testTag("live_framing_guidance"),
                        color = ScareTextMuted, style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
                }
            }
        }
    }
}

@Composable
private fun LiveMetrics(metrics: List<LiveMetric>, fallback: Boolean) {
    @Composable fun Metric(metric: LiveMetric, modifier: Modifier) {
        Surface(modifier.heightIn(min = 60.dp).testTag("live_metric_${metric.label}").semantics(mergeDescendants = true) {},
            color = ScareSurface, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                Text(if (metric.unit == null) metric.value else "${metric.value} ${stringResource(metric.unit)}",
                    color = ScareText, style = ScareHeadingMedium.copy(fontSize = 20.sp, lineHeight = 28.sp))
                Text(stringResource(metric.label), color = ScareTextMuted, textAlign = TextAlign.Center,
                    style = ScareCaption.copy(fontSize = 10.sp, lineHeight = 14.sp))
            }
        }
    }
    if (fallback) Column(Modifier.fillMaxWidth().testTag("live_metrics"), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        metrics.forEach { Metric(it, Modifier.fillMaxWidth()) }
    } else Row(Modifier.fillMaxWidth().testTag("live_metrics"), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        metrics.forEach { Metric(it, Modifier.weight(1f)) }
    }
}

@Composable
private fun LiveControls(controls: List<LiveControl>, onEvent: (WorkoutUserEvent) -> Unit, horizontal: Boolean) {
    if (controls.isEmpty()) return
    if (horizontal && controls.size == 2) Row(Modifier.fillMaxWidth().testTag("live_controls"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        controls.forEach { LiveAction(it, onEvent, Modifier.weight(1f), primaryEnd = true) }
    } else Column(Modifier.fillMaxWidth().testTag("live_controls"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        controls.forEach { LiveAction(it, onEvent, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun LiveAction(control: LiveControl, onEvent: (WorkoutUserEvent) -> Unit, modifier: Modifier, primaryEnd: Boolean = false) {
    val secondary = control.event in listOf(WorkoutUserEvent.PAUSE, WorkoutUserEvent.CONTINUE_WORKOUT,
        WorkoutUserEvent.CANCEL_DISCARD, WorkoutUserEvent.REQUEST_DISCARD) ||
        control.event == WorkoutUserEvent.REQUEST_EXIT && !primaryEnd
    val color = if (control.event == WorkoutUserEvent.REQUEST_DISCARD) ScareError else if (secondary) ScareText else ScareBackground
    Button(onClick = { onEvent(control.event) }, enabled = control.enabled,
        modifier = modifier.heightIn(min = 48.dp).testTag("live_action_${control.event.name}"),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (secondary) ScareSurfaceRaised else ScarePrimary,
            contentColor = color, disabledContainerColor = ScareSurfaceRaised, disabledContentColor = ScareTextMuted)) {
        Text(stringResource(control.label), textAlign = TextAlign.Center,
            style = ScareBody.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
    }
}
