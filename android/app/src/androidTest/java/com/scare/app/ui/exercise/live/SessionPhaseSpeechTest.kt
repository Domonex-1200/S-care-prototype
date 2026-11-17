package com.scare.app.ui.exercise.live

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.scare.app.session.*
import com.scare.app.ui.components.ScareVisualTone
import com.scare.app.ui.theme.ScareTheme
import org.junit.*
import org.junit.Assert.*

class SessionPhaseSpeechTest {
    @get:Rule val compose = createComposeRule()
    private val engine = RecordingSpeechEngine()
    private val settings = testVoiceSettings()
    private val current = mutableStateOf(LiveDisplay(com.scare.app.R.string.live_unavailable,
        com.scare.app.R.string.live_unavailable, com.scare.app.R.string.live_unavailable,
        ScareVisualTone.Neutral, emptyList(), progress = WorkoutSessionProgress.PREPARING,
        phaseScope = "session/1", readiness = WorkoutReadiness(CameraReadiness.MISSING)))
    @After fun close() { settings.close() }
    @Test fun preparationCountsStartAndRecoverySpeakWithoutReplayingEveryFrame() {
        compose.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings,
                LocalCoachingSpeechEngineFactory provides { engine }) {
                ExerciseLiveContent("스쿼트", current.value, {}, Modifier.width(390.dp).height(844.dp), {})
            }
        } }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); assertTrue(engine.spoken.last().contains("준비")) }
        for (second in 5 downTo 1) {
            compose.runOnIdle { current.value = current.value.copy(readiness = WorkoutReadiness(CameraReadiness.READY, second)) }
            compose.runOnIdle { assertEquals(second.toString(), engine.spoken.last()) }
        }
        compose.runOnIdle { current.value = current.value.copy(progress = WorkoutSessionProgress.MEASURING) }
        compose.runOnIdle { assertEquals("운동을 시작합니다.", engine.spoken.last()) }
        val count = engine.spoken.size
        repeat(3) { n -> compose.runOnIdle { current.value = current.value.copy(analysisFrameKey = "frame/$n") } }
        compose.runOnIdle { assertEquals(count, engine.spoken.size)
            current.value = current.value.copy(progress = WorkoutSessionProgress.PREPARING, phaseScope = "session/2",
                readiness = WorkoutReadiness(CameraReadiness.MISSING, recovering = true)) }
        compose.runOnIdle { assertTrue(engine.spoken.last().contains("잠시 멈춥니다")) }
    }
}
