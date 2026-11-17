package com.scare.app.ui.exercise.live

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class CoachingSpeechEngineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) { instrumentation.runOnMainSync(block); instrumentation.waitForIdleSync() }
    private class Client(var language: Int = TextToSpeech.LANG_AVAILABLE, var listening: Int = TextToSpeech.SUCCESS) : CoachingTtsClient {
        lateinit var listener: UtteranceProgressListener
        val ids = mutableListOf<String>()
        var result = TextToSpeech.SUCCESS
        var stops = 0
        var shutdowns = 0
        override fun korean() = language
        override fun listen(listener: UtteranceProgressListener): Int { this.listener = listener; return listening }
        override fun speak(text: String, id: String): Int { ids.add(id); return result }
        override fun stop() { stops++ }
        override fun shutdown() { shutdowns++ }
    }
    @Test fun synchronousInitializationAndQueueAcceptanceWaitForRealStartCallback() {
        val client = Client(); val states = mutableListOf<SpeechEngineState>(); var creations = 0
        val engine = AndroidCoachingSpeechEngine(instrumentation.targetContext) { _, initialized -> creations++; initialized(TextToSpeech.SUCCESS); client }
        try {
            main { engine.initialize(states::add); engine.initialize(states::add) }
            assertEquals(1, creations); assertEquals(SpeechEngineState.READY, states.last())
            main { assertTrue(engine.speak("자세를 확인해 주세요.")) }
            assertEquals(SpeechEngineState.QUEUED, states.last())
            main { client.listener.onStart(client.ids.last()) }
            assertEquals(SpeechEngineState.SPEAKING, states.last())
            main { client.listener.onDone(client.ids.last()) }
            assertEquals(SpeechEngineState.READY, states.last())
        } finally { main { engine.shutdown() } }
    }
    @Test fun oldUtterancesAndCallbacksAfterStopOrShutdownCannotChangeState() {
        val client = Client(); val states = mutableListOf<SpeechEngineState>()
        val engine = AndroidCoachingSpeechEngine(instrumentation.targetContext) { _, initialized -> initialized(0); client }
        main { engine.initialize(states::add) }
        main { engine.speak("첫 안내") }; val first = client.ids.last()
        main { engine.stop(); engine.speak("새 안내") }; val second = client.ids.last()
        main { client.listener.onDone(first); client.listener.onError(first, TextToSpeech.ERROR) }
        assertEquals(SpeechEngineState.QUEUED, states.last())
        main { client.listener.onStart(second) }; assertEquals(SpeechEngineState.SPEAKING, states.last())
        main { engine.stop(); client.listener.onStart(second) }; assertEquals(SpeechEngineState.READY, states.last())
        main { engine.shutdown(); engine.shutdown() }; val size = states.size
        main { client.listener.onDone(second) }; assertEquals(size, states.size); assertEquals(1, client.shutdowns)
    }
    @Test fun initializationLanguageAndListenerFailuresAreUnavailable() {
        listOf(Triple(TextToSpeech.ERROR, TextToSpeech.LANG_AVAILABLE, 0),
            Triple(0, TextToSpeech.LANG_NOT_SUPPORTED, 0), Triple(0, TextToSpeech.LANG_MISSING_DATA, 0),
            Triple(0, TextToSpeech.LANG_AVAILABLE, TextToSpeech.ERROR)).forEach { (init, language, listening) ->
            val states = mutableListOf<SpeechEngineState>(); val client = Client(language, listening)
            val engine = AndroidCoachingSpeechEngine(instrumentation.targetContext) { _, initialized -> initialized(init); client }
            try { main { engine.initialize(states::add) }; assertEquals(SpeechEngineState.UNAVAILABLE, states.last())
                main { assertFalse(engine.speak("안내")) }
            } finally { main { engine.shutdown() } }
        }
    }
    @Test fun lateInitializationAfterShutdownIsIgnoredAndSpeakFailureIsUnavailable() {
        val client = Client(); val states = mutableListOf<SpeechEngineState>(); lateinit var complete: (Int) -> Unit
        val engine = AndroidCoachingSpeechEngine(instrumentation.targetContext) { _, initialized -> complete = initialized; client }
        main { engine.initialize(states::add); engine.shutdown(); complete(0) }
        assertEquals(listOf(SpeechEngineState.INITIALIZING), states)
        val second = AndroidCoachingSpeechEngine(instrumentation.targetContext) { _, initialized -> initialized(0); client }
        try { main { second.initialize(states::add) }; client.result = TextToSpeech.ERROR
            main { assertFalse(second.speak("안내")) }; assertEquals(SpeechEngineState.UNAVAILABLE, states.last())
        } finally { main { second.shutdown() } }
    }
}
