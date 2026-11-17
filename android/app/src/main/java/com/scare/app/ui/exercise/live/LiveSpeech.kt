package com.scare.app.ui.exercise.live

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.scare.app.R
import com.scare.app.data.settings.AndroidVoiceCoachingSettings
import com.scare.app.data.settings.VoiceCoachingSettings

internal val LocalCoachingSpeechEngineFactory = staticCompositionLocalOf<(Context) -> CoachingSpeechEngine> {
    { AndroidCoachingSpeechEngine(it) }
}
internal val LocalVoiceCoachingSettings = staticCompositionLocalOf<VoiceCoachingSettings?> { null }
private val policySaver = Saver<CoachingSpeechPolicy, List<Any>>(
    save = { listOf(it.lastIdentity.orEmpty(), it.blockedFrame.orEmpty(), it.needsFreshFrame,
        it.lastFrame.orEmpty(), it.spokenFrame.orEmpty(), it.scope.orEmpty(), it.retiredScopes.joinToString("\n")) },
    restore = { CoachingSpeechPolicy((it[0] as String).ifEmpty { null },
        (it[1] as String).ifEmpty { null }, it[2] as Boolean,
        (it.getOrNull(3) as? String)?.ifEmpty { null }, (it.getOrNull(4) as? String)?.ifEmpty { null },
        (it.getOrNull(5) as? String)?.ifEmpty { null },
        (it.getOrNull(6) as? String)?.split('\n')?.filter { it.isNotEmpty() }?.toMutableSet() ?: mutableSetOf()) }
)
internal data class LiveVoice(val header: Int, val detail: Int, val state: SpeechEngineState,
    val enabled: Boolean, val loaded: Boolean, val onEnabledChange: (Boolean) -> Unit)

internal fun voiceHeaderResource(enabled: Boolean, loaded: Boolean, state: SpeechEngineState, waiting: Boolean): Int = when {
    !loaded -> R.string.live_voice_initializing
    !enabled -> R.string.live_voice_off
    state == SpeechEngineState.UNAVAILABLE -> R.string.live_v2_voice_unavailable
    state == SpeechEngineState.INITIALIZING || state == SpeechEngineState.QUEUED -> R.string.live_voice_initializing
    state == SpeechEngineState.SPEAKING -> R.string.live_voice_speaking
    waiting -> R.string.live_v2_voice_wait
    else -> R.string.live_voice_ready
}

/** The composition owns native speech; only its logical dedupe memory survives recreation. */
@Composable
internal fun rememberLiveVoice(display: LiveDisplay): LiveVoice {
    val context = LocalContext.current.applicationContext
    val injectedSettings = LocalVoiceCoachingSettings.current
    val settings = remember(context, injectedSettings) { injectedSettings ?: AndroidVoiceCoachingSettings.get(context) }
    val preference by settings.state.collectAsState()
    val workoutSettings = remember(context) { com.scare.app.data.settings.AndroidWorkoutPreferences.get(context) }
    val workoutPreference by workoutSettings.state.collectAsState()
    val factory = LocalCoachingSpeechEngineFactory.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val engine = remember(context, factory, lifecycle) { factory(context) }
    val policy = rememberSaveable(saver = policySaver) { CoachingSpeechPolicy() }
    // A restored barrier may predate callbacks already present in the retained ViewModel.
    // Anchor each new speech resource to its current evidence, never to a clock/delay.
    remember(engine, lifecycle, policy) { policy.suspendAt(display.analysisFrameKey) }
    var engineState by remember(engine) { mutableStateOf(SpeechEngineState.INITIALIZING) }
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val currentDisplay by rememberUpdatedState(display)
    val command = display.speechCommand
    val phrase = command?.let { stringResource(it.message) }
    val phaseCue = sessionSpeechCue(display, workoutPreference.speakCountdown)
    var spokenPhase by remember(engine) { mutableStateOf<String?>(null) }
    var phaseInFlight by remember(engine) { mutableStateOf(false) }
    DisposableEffect(engine, lifecycle) {
        var disposed = false
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    foreground = false
                    policy.suspendAt(currentDisplay.analysisFrameKey)
                    engine.stop()
                }
                Lifecycle.Event.ON_START -> {
                    if (stopped) policy.suspendAt(currentDisplay.analysisFrameKey)
                    foreground = true
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        engine.initialize { if (!disposed) engineState = it }
        onDispose {
            disposed = true
            lifecycle.removeObserver(observer)
            engine.stop()
            engine.shutdown()
        }
    }
    LaunchedEffect(engine, command, phaseCue, display.analysisFrameKey, display.showsCurrentAnalysis, foreground, engineState, preference.enabled, preference.loaded) {
        if (!foreground || !preference.loaded || !preference.enabled) {
            policy.suspendAt(display.analysisFrameKey)
            engine.stop()
            phaseInFlight = false
            return@LaunchedEffect
        }
        if (phaseCue != null && phaseCue.key != spokenPhase && engineState in setOf(
                SpeechEngineState.READY, SpeechEngineState.SPEAKING, SpeechEngineState.QUEUED)) {
            policy.suspendAt(display.analysisFrameKey)
            engine.stop()
            if (engine.speak(phaseCue.text)) { spokenPhase = phaseCue.key; phaseInFlight = true }
            return@LaunchedEffect
        }
        if (phaseInFlight) {
            if (engineState in setOf(SpeechEngineState.READY, SpeechEngineState.UNAVAILABLE)) phaseInFlight = false
            else return@LaunchedEffect
        }
        val ready = engineState == SpeechEngineState.READY
        when (policy.update(command, display.analysisFrameKey, display.showsCurrentAnalysis && foreground && settings.state.value.loaded && settings.state.value.enabled, ready)) {
            SpeechAction.SPEAK -> if (phrase != null) engine.speak(phrase)
            SpeechAction.STOP -> engine.stop()
            SpeechAction.NONE -> Unit
        }
    }
    val unavailable = engineState == SpeechEngineState.UNAVAILABLE
    val waiting = !foreground || !display.showsCurrentAnalysis
    val detail = when {
        preference.storageFailed -> R.string.live_voice_storage_error
        !preference.loaded -> R.string.live_v2_waiting
        !preference.enabled -> R.string.live_voice_off_detail
        unavailable -> R.string.live_v2_unavailable
        engineState == SpeechEngineState.SPEAKING -> R.string.live_v2_speaking
        waiting || engineState == SpeechEngineState.INITIALIZING || engineState == SpeechEngineState.QUEUED -> R.string.live_v2_waiting
        else -> R.string.live_v2_coaching_on
    }
    return LiveVoice(voiceHeaderResource(preference.enabled, preference.loaded, engineState, waiting), detail, engineState,
        preference.enabled, preference.loaded) { enabled ->
        // Synchronous stop/barrier: do not wait for preference IO or the next recomposition.
        policy.suspendAt(currentDisplay.analysisFrameKey)
        engine.stop()
        settings.setEnabled(enabled)
    }
}

@Composable
internal fun WorkoutCompletionSpeech(identity: String) {
    rememberLiveVoice(LiveDisplay(R.string.live_unavailable, R.string.live_unavailable,
        R.string.live_unavailable, com.scare.app.ui.components.ScareVisualTone.Neutral, emptyList(),
        progress = com.scare.app.session.WorkoutSessionProgress.FINISHED, phaseScope = identity))
}
