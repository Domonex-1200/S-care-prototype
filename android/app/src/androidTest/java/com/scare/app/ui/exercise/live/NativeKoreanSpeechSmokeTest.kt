package com.scare.app.ui.exercise.live

import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Native callbacks only. This test cannot certify audible sound or human listening. */
class NativeKoreanSpeechSmokeTest {
    @Test fun installedEngineCanStartAndCompleteKoreanUtterance() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val initialized = CountDownLatch(1); val started = CountDownLatch(1); val done = CountDownLatch(1)
        val state = AtomicReference(SpeechEngineState.INITIALIZING)
        val engine = AndroidCoachingSpeechEngine(instrumentation.targetContext)
        try {
            instrumentation.runOnMainSync { engine.initialize {
                state.set(it)
                if (it == SpeechEngineState.READY || it == SpeechEngineState.UNAVAILABLE) initialized.countDown()
                if (it == SpeechEngineState.SPEAKING) started.countDown()
                if (started.count == 0L && it == SpeechEngineState.READY) done.countDown()
            } }
            assertTrue("Native initialization callback timed out", initialized.await(20, TimeUnit.SECONDS))
            assumeTrue("Installed engine does not provide Korean TTS", state.get() == SpeechEngineState.READY)
            instrumentation.runOnMainSync { assertTrue(engine.speak("조금 더 깊이 앉아 주세요.")) }
            assertTrue("No native onStart callback", started.await(20, TimeUnit.SECONDS))
            assertTrue("No native onDone callback", done.await(20, TimeUnit.SECONDS))
        } finally { instrumentation.runOnMainSync { engine.stop(); engine.shutdown() } }
    }
}
