package com.scare.app.ui.my

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.scare.app.data.settings.AndroidWorkoutPreferences
import com.scare.app.data.settings.AndroidVoiceCoachingSettings
import com.scare.app.ui.theme.*

@Composable
internal fun WorkoutSettingsScreen(goals: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val store = remember(context) { AndroidWorkoutPreferences.get(context) }
    val value by store.state.collectAsState()
    val voice = remember(context) { AndroidVoiceCoachingSettings.get(context) }
    val speech by voice.state.collectAsState()
    Surface(modifier.fillMaxSize(), color = ScareBackground) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            TextButton(onBack) { Text("‹ 내 정보로") }
            Text(if (goals) "기본 운동 목표" else "앱 설정", color = ScareText, style = ScareHeadingLarge)
            Text("설정은 이 휴대폰에 바로 저장됩니다.", color = ScareTextMuted)
            if (goals) {
                Text("다음에 선택하는 운동의 기본값이에요. 운동 시작 전에 다시 조정할 수 있어요.", color = ScareTextMuted)
                SettingNumber("세트당 반복 횟수", value.repetitions, "회", 1..100, 1, "goal_repetitions") { n -> store.update { it.copy(repetitions = n) } }
                SettingNumber("기본 세트 수", value.sets, "세트", 1..20, 1, "goal_sets") { n -> store.update { it.copy(sets = n) } }
                SettingNumber("플랭크 세트당 시간", value.plankSeconds, "초", 5..3600, 5, "goal_plank_seconds") { n -> store.update { it.copy(plankSeconds = n) } }
            } else {
                SettingNumber("세트 사이 휴식 시간", value.restSeconds, "초", com.scare.app.data.settings.WorkoutRestSeconds, 1, "setting_rest_time",
                    showSlider = true) { n -> store.update { it.copy(restSeconds = n) } }
                Text("5초~3분. 다음 운동부터 적용돼요.", color = ScareTextMuted)
                SettingSwitch("휴식 후 다음 세트 자동 시작", value.automaticNextSet, "setting_auto_next_set") { enabled ->
                    store.update { it.copy(automaticNextSet = enabled) }
                }
                Text(if (value.automaticNextSet) "휴식이 끝나면 자세 확인을 시작해요."
                    else "휴식이 끝나면 ‘다음 세트 시작’을 눌러 주세요.", color = ScareTextMuted)
                SettingNumber("운동 시작 준비 시간", value.preparationSeconds, "초", 3..10, 1, "setting_countdown") { n -> store.update { it.copy(preparationSeconds = n) } }
                SettingNumber("자세 복귀 후 측정 재개 시간", value.recoverySeconds, "초", 1..10, 1, "setting_recovery_countdown") { n ->
                    store.update { it.copy(recoverySeconds = n) }
                }
                SettingSwitch("음성 코칭", speech.enabled, "setting_voice", speech.loaded, voice::setEnabled)
                SettingSwitch("준비·재개·휴식 카운트 음성", value.speakCountdown, "setting_countdown_voice") { n -> store.update { it.copy(speakCountdown = n) } }
                SettingSwitch("전면 카메라로 시작", value.frontCamera, "setting_front_camera") { n -> store.update { it.copy(frontCamera = n) } }
                Text("운동 화면에서도 전면·후면을 바꾸고 기기가 지원하는 줌과 밝기를 조절할 수 있습니다.", color = ScareTextMuted)
                Text("소리가 들리지 않으면 휴대폰의 미디어 음량과 한국어 음성 합성 설정을 확인해 주세요.", color = ScareTextMuted)
                VoiceTestControls()
                if (speech.storageFailed) Text("음성 설정을 저장하지 못했습니다. 다시 선택해 주세요.", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable private fun VoiceTestControls() {
    val context = LocalContext.current
    val engine = remember(context) { com.scare.app.ui.exercise.live.AndroidCoachingSpeechEngine(context.applicationContext) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf(com.scare.app.ui.exercise.live.SpeechEngineState.INITIALIZING) }
    DisposableEffect(engine, lifecycle) {
        var active = true
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) engine.stop()
        }
        lifecycle.addObserver(observer)
        engine.initialize { if (active) status = it }
        onDispose { active = false; lifecycle.removeObserver(observer); engine.stop(); engine.shutdown() }
    }
    OutlinedButton({ engine.speak("음성 안내 테스트입니다. 운동을 준비해 주세요. 오, 사, 삼, 이, 일. 운동을 시작합니다.") },
        enabled = status == com.scare.app.ui.exercise.live.SpeechEngineState.READY,
        modifier = Modifier.testTag("setting_voice_test")) { Text("음성 안내 테스트") }
    TextButton({
        runCatching { context.startActivity(android.content.Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
            .onFailure { android.widget.Toast.makeText(context, "휴대폰 설정에서 한국어 음성 합성 데이터를 확인해 주세요.", android.widget.Toast.LENGTH_LONG).show() }
    }) { Text("한국어 음성 데이터 설정") }
    if (status == com.scare.app.ui.exercise.live.SpeechEngineState.UNAVAILABLE)
        Text("한국어 음성 엔진을 사용할 수 없어요. 음성 데이터를 설치하고 앱을 다시 열어 주세요.", color = MaterialTheme.colorScheme.error)
}

@Composable private fun SettingNumber(label: String, value: Int, unit: String, range: IntRange, step: Int,
    tag: String, showSlider: Boolean = false, changed: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = ScareText, style = ScareHeadingMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton({ changed((value - step).coerceIn(range)) }, enabled = value > range.first, modifier = Modifier.testTag("${tag}_minus")) { Text("−") }
            Text("$value $unit", color = ScarePrimary, modifier = Modifier.padding(12.dp).testTag(tag))
            OutlinedButton({ changed((value + step).coerceIn(range)) }, enabled = value < range.last, modifier = Modifier.testTag("${tag}_plus")) { Text("+") }
        }
        if (showSlider) Slider(value = value.toFloat(), onValueChange = { changed(kotlin.math.round(it).toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(), modifier = Modifier.testTag("${tag}_slider"))
    }
}

@Composable private fun SettingSwitch(label: String, value: Boolean, tag: String, enabled: Boolean = true, changed: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = ScareText)
        Switch(value, changed, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}
