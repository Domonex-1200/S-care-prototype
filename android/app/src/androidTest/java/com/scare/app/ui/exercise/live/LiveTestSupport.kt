package com.scare.app.ui.exercise.live

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performScrollTo

/** Reveal actions in the scrollable live layout, including smaller phones and large text. */
internal fun SemanticsNodeInteraction.revealLiveElement(): SemanticsNodeInteraction {
    var parent = fetchSemanticsNode().parent
    while (parent != null) {
        if (parent.config.contains(SemanticsActions.ScrollBy)) return performScrollTo()
        parent = parent.parent
    }
    return this
}
internal class RecordingSpeechEngine(private val initial: SpeechEngineState = SpeechEngineState.READY,
    private val onShutdown: () -> Unit = {}) : CoachingSpeechEngine {
    val spoken = mutableListOf<String>()
    var stops = 0
    var shutdowns = 0
    var initializations = 0
    private var listener: (SpeechEngineState) -> Unit = {}
    override fun initialize(onState: (SpeechEngineState) -> Unit) { initializations++; listener = onState; onState(initial) }
    override fun speak(text: String): Boolean { spoken.add(text); listener(SpeechEngineState.SPEAKING); return true }
    override fun stop() { stops++; if (initial != SpeechEngineState.UNAVAILABLE) listener(SpeechEngineState.READY) }
    fun finish() { listener(SpeechEngineState.READY) }
    override fun shutdown() { shutdowns++; onShutdown() }
}

/** Isolates UI fixtures from the device's real persisted choice. */
internal fun testVoiceSettings(enabled: Boolean = true) = com.scare.app.data.settings.VoiceCoachingSettings(
    object : com.scare.app.data.settings.VoiceSettingsStorage {
        private var value = enabled
        override fun readEnabled() = value
        override fun writeEnabled(enabled: Boolean): Boolean { value = enabled; return true }
    }, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined))
