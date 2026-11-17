package com.scare.app.ui.exercise.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

internal enum class SpeechEngineState { INITIALIZING, READY, QUEUED, SPEAKING, UNAVAILABLE }
internal interface CoachingSpeechEngine {
    fun initialize(onState: (SpeechEngineState) -> Unit)
    fun speak(text: String): Boolean
    fun stop()
    fun shutdown()
}

/** Small native seam for deterministic Android callback tests. */
internal interface CoachingTtsClient {
    fun korean(): Int
    fun listen(listener: UtteranceProgressListener): Int
    fun speak(text: String, id: String): Int
    fun stop()
    fun shutdown()
}
private class PlatformCoachingTtsClient(private val engine: TextToSpeech) : CoachingTtsClient {
    override fun korean(): Int {
        engine.setAudioAttributes(android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
        return engine.setLanguage(Locale.KOREAN)
    }
    override fun listen(listener: UtteranceProgressListener) = engine.setOnUtteranceProgressListener(listener)
    override fun speak(text: String, id: String) = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    override fun stop() { engine.stop() }
    override fun shutdown() { engine.shutdown() }
}

/** Application-context resource. All publication returns to main; late callbacks cannot revive it. */
internal class AndroidCoachingSpeechEngine(private val context: Context,
    private val createClient: (Context, (Int) -> Unit) -> CoachingTtsClient = { app, initialized ->
        PlatformCoachingTtsClient(TextToSpeech(app, initialized))
    }) : CoachingSpeechEngine {
    private val main = Handler(Looper.getMainLooper())
    private var tts: CoachingTtsClient? = null
    private var initializationStarted = false
    private var initializationHandled = false
    private var listener: (SpeechEngineState) -> Unit = {}
    private var initialized = false
    private var closed = false
    private var serial = 0L
    private var utterance: String? = null
    private var state = SpeechEngineState.INITIALIZING

    override fun initialize(onState: (SpeechEngineState) -> Unit) {
        if (closed || initializationStarted) return
        initializationStarted = true
        listener = onState
        publish(SpeechEngineState.INITIALIZING)
        try {
            tts = createClient(context.applicationContext) { result ->
                main.post {
                    if (!closed && !initializationHandled) {
                        initializationHandled = true
                        try {
                            val engine = tts
                            val language = if (result == TextToSpeech.SUCCESS && engine != null)
                                engine.korean() else TextToSpeech.LANG_NOT_SUPPORTED
                            initialized = language >= TextToSpeech.LANG_AVAILABLE
                            val listening = if (initialized) engine?.listen(object : UtteranceProgressListener() {
                                override fun onStart(id: String?) = callback(id, SpeechEngineState.SPEAKING)
                                override fun onDone(id: String?) = callback(id, SpeechEngineState.READY)
                                override fun onStop(id: String?, interrupted: Boolean) = callback(id, SpeechEngineState.READY)
                                @Deprecated("Framework callback")
                                override fun onError(id: String?) = callback(id, SpeechEngineState.UNAVAILABLE)
                                override fun onError(id: String?, errorCode: Int) = callback(id, SpeechEngineState.UNAVAILABLE)
                            }) else TextToSpeech.ERROR
                            initialized = initialized && listening == TextToSpeech.SUCCESS
                            publish(if (initialized) SpeechEngineState.READY else SpeechEngineState.UNAVAILABLE)
                        } catch (_: RuntimeException) { fail() }
                    }
                }
            }
        } catch (_: RuntimeException) { fail() }
    }

    private fun callback(id: String?, next: SpeechEngineState) {
        main.post {
            if (!closed && id != null && id == utterance) {
                if (next != SpeechEngineState.SPEAKING) utterance = null
                if (next == SpeechEngineState.UNAVAILABLE) initialized = false
                publish(next)
            }
        }
    }
    override fun speak(text: String): Boolean {
        if (closed || !initialized || state == SpeechEngineState.UNAVAILABLE) return false
        return try {
            val id = "coaching-${++serial}"
            utterance = id
            if (tts?.speak(text, id) == TextToSpeech.SUCCESS) {
                // Queue acceptance is not proof of audible/start state. Wait for onStart.
                publish(SpeechEngineState.QUEUED)
                true
            } else { fail(); false }
        } catch (_: RuntimeException) { fail(); false }
    }
    override fun stop() {
        if (closed) return
        utterance = null
        try { tts?.stop() } catch (_: RuntimeException) { fail(); return }
        if (initialized) publish(SpeechEngineState.READY)
    }
    override fun shutdown() {
        if (closed) return
        closed = true
        utterance = null
        main.removeCallbacksAndMessages(null)
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        listener = {}
    }
    private fun fail() {
        initialized = false
        utterance = null
        runCatching { tts?.stop() }
        publish(SpeechEngineState.UNAVAILABLE)
    }
    private fun publish(next: SpeechEngineState) {
        if (!closed) { state = next; listener(next) }
    }
}
