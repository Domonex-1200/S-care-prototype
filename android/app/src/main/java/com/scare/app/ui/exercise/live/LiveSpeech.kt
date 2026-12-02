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
import android.os.SystemClock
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
    val plankMeasuring = display.silencesPostureSpeech()
    val command = display.speechCommand.takeUnless { plankMeasuring }
    val phrase = command?.let { stringResource(it.message) }
    val cameraDirection = display.cameraGuidance?.speech?.let { stringResource(it) }
    val phaseCue = sessionSpeechCue(display, workoutPreference.speakCountdown, cameraDirection)
    var spokenPhase by remember(engine) { mutableStateOf<String?>(null) }
    var plankStartScope by remember(engine) { mutableStateOf<String?>(null) }
    var spokenCameraGuide by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraGuideRepeat = remember(engine) { SpeechRepeatGate(20_000L, 20_000L) }
    val postureRepeat = remember(engine) { SpeechRepeatGate(7_000L, 18_000L) }
    var spokenRep by rememberSaveable(display.completedSetCount) { mutableIntStateOf(0) }
    var coachAllowed by remember(engine) { mutableStateOf(true) }
    var lastUtteranceAt by remember(engine) { mutableLongStateOf(0L) }
    var lastSpeechFinishedAt by remember(engine) { mutableLongStateOf(0L) }
    var betweenUtterances by remember(engine) { mutableStateOf(false) }
    LaunchedEffect(lastUtteranceAt) {
        if (lastUtteranceAt > 0) {
            kotlinx.coroutines.delay((lastUtteranceAt + 1_200 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            coachAllowed = true
        }
    }
    LaunchedEffect(lastSpeechFinishedAt, phaseCue?.countdown) {
        if (lastSpeechFinishedAt > 0) {
            val gap = if (phaseCue?.countdown == true) 80L else 280L
            kotlinx.coroutines.delay((lastSpeechFinishedAt + gap - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            betweenUtterances = false
        }
    }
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
        engine.initialize { next ->
            if (!disposed) {
                if (currentDisplay.phaseScope != null && next == SpeechEngineState.READY &&
                    engineState in setOf(SpeechEngineState.SPEAKING, SpeechEngineState.QUEUED)) {
                    betweenUtterances = true
                    lastSpeechFinishedAt = SystemClock.elapsedRealtime()
                }
                engineState = next
            }
        }
        onDispose {
            disposed = true
            lifecycle.removeObserver(observer)
            engine.stop()
            engine.shutdown()
        }
    }
    LaunchedEffect(engine, command, phaseCue, display.analysisFrameKey, display.showsCurrentAnalysis,
        display.acceptedRepetition, foreground, engineState, preference.enabled, preference.loaded,
        coachAllowed, betweenUtterances, plankMeasuring) {
        if (!foreground || !preference.loaded || !preference.enabled) {
            policy.suspendAt(display.analysisFrameKey)
            engine.stop()
            spokenRep = maxOf(spokenRep, display.acceptedRepetition ?: 0)
            return@LaunchedEffect
        }
        if (plankMeasuring && display.phaseScope != null && plankStartScope != display.phaseScope) {
            plankStartScope = display.phaseScope
            policy.suspendAt(display.analysisFrameKey)
            if (engineState == SpeechEngineState.SPEAKING || engineState == SpeechEngineState.QUEUED) {
                engine.stop()
                return@LaunchedEffect
            }
        }
        val now = SystemClock.elapsedRealtime()
        val cameraCue = phaseCue?.key?.endsWith("/CAMERA") == true
        val cameraAllowed = !cameraCue || (phaseCue?.key != spokenCameraGuide &&
            cameraGuideRepeat.allows("camera", now))
        if (phaseCue != null && phaseCue.key != spokenPhase && cameraAllowed) {
            if (engineState != SpeechEngineState.READY || betweenUtterances) return@LaunchedEffect
            policy.suspendAt(display.analysisFrameKey)
            if (engine.speak(phaseCue.text)) {
                spokenPhase = phaseCue.key
                if (cameraCue) {
                    spokenCameraGuide = phaseCue.key
                    cameraGuideRepeat.record("camera", now)
                }
                if (display.readiness != null) {
                    coachAllowed = false
                    lastUtteranceAt = SystemClock.elapsedRealtime()
                }
            }
            return@LaunchedEffect
        }
        val ready = engineState == SpeechEngineState.READY && coachAllowed && !betweenUtterances
        val count = display.acceptedRepetition ?: 0
        if (ready && display.progress == com.scare.app.session.WorkoutSessionProgress.MEASURING && count > spokenRep) {
            if (engine.speak("$count 회")) {
                spokenRep = count
                coachAllowed = false
                lastUtteranceAt = SystemClock.elapsedRealtime()
                return@LaunchedEffect
            }
        }
        val canCoach = ready && command != null && postureRepeat.allows(command.code, now)
        when (policy.update(command, display.analysisFrameKey, display.showsCurrentAnalysis && foreground && settings.state.value.loaded && settings.state.value.enabled, canCoach)) {
            SpeechAction.SPEAK -> if (phrase != null && engine.speak(phrase) && display.readiness != null) {
                command?.let { postureRepeat.record(it.code, now) }
                coachAllowed = false
                lastUtteranceAt = SystemClock.elapsedRealtime()
            }
            SpeechAction.STOP -> if (display.progress != com.scare.app.session.WorkoutSessionProgress.MEASURING) engine.stop()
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
internal fun WorkoutCompletionSpeech(identity: String, finalSetRepetitions: Int? = null) {
    rememberLiveVoice(LiveDisplay(R.string.live_unavailable, R.string.live_unavailable,
        R.string.live_unavailable, com.scare.app.ui.components.ScareVisualTone.Neutral, emptyList(),
        progress = com.scare.app.session.WorkoutSessionProgress.FINISHED, phaseScope = identity,
        acceptedRepetition = finalSetRepetitions))
}
