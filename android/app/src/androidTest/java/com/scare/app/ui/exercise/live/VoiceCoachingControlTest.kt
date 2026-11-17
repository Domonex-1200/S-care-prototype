package com.scare.app.ui.exercise.live

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.*
import com.scare.app.session.*
import com.scare.app.ui.theme.ScareTheme
import java.time.Instant
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VoiceCoachingControlTest {
    @get:Rule val compose = createComposeRule()
    private val settings = testVoiceSettings()
    private val engine = RecordingSpeechEngine()
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private fun display(timestamp: Long, code: String = "squat_too_shallow") = repetitionLiveDisplay(
        WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2), clock).state.copy(
            progress = WorkoutSessionProgress.MEASURING, measurementSegmentId = 1), PoseTrackingStatus.TRACKING,
        listOf(PostureFeedback(object : FeedbackCode { override val value = code }, FeedbackSeverity.ERROR, null)), timestamp)
    private val current = mutableStateOf(display(1))
    @After fun close() { settings.close() }
    private fun show(small: Boolean = false, speech: RecordingSpeechEngine = engine) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings, LocalCoachingSpeechEngineFactory provides { speech },
                LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                ExerciseLiveContent("스쿼트", current.value, {}, Modifier.width(if (small) 320.dp else 390.dp).height(if (small) 500.dp else 844.dp), cameraContent = {})
            }
        } }
    }
    @Test fun offStopsImmediatelyAndOnRequiresFreshEvidence() {
        show(); compose.runOnIdle { current.value = display(2) }
        compose.runOnIdle { assertEquals(1, engine.spoken.size) }
        compose.onNodeWithTag("live_voice_toggle").assertIsOn().performClick()
        compose.onNodeWithTag("live_voice_toggle").assertIsOff()
        compose.onNodeWithText("음성 꺼짐").assertExists()
        compose.runOnIdle { assertTrue(engine.stops > 0); current.value = display(3) }
        compose.runOnIdle { assertEquals(1, engine.spoken.size) }
        compose.onNodeWithTag("live_voice_toggle").performClick()
        compose.runOnIdle { assertEquals(1, engine.spoken.size); current.value = display(4) }
        compose.runOnIdle { assertEquals(2, engine.spoken.size) }
    }
    @Test fun fastDifferentErrorsWaitForCurrentSpeechAndOnlyLatestIsSpoken() {
        show(); compose.runOnIdle { current.value = display(2) }
        compose.runOnIdle { current.value = display(3, "squat_knee_inward") }
        compose.runOnIdle { current.value = display(4, "squat_excessive_trunk_lean") }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); engine.finish() }
        compose.runOnIdle { assertEquals(2, engine.spoken.size); assertNotEquals(engine.spoken.first(), engine.spoken.last()) }
    }
    @Test fun smallScreenAndLargeFontKeepToggleReachableWithAccessibleTouchTarget() {
        show(small = true)
        compose.onNodeWithTag("live_voice_toggle").revealLiveElement().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("음성 꺼짐").assertExists()
        compose.onNodeWithTag("live_action_PAUSE").revealLiveElement().assertIsDisplayed().assertIsEnabled()
    }
    @Test fun allFourExerciseScreensObserveTheSameDeviceChoiceWithoutOwningSettings() {
        val selected = mutableStateOf(0)
        compose.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings, LocalCoachingSpeechEngineFactory provides { engine }) {
                androidx.compose.runtime.key(selected.value) {
                    when (selected.value) {
                        0 -> com.scare.app.ui.exercise.squat.SquatExerciseScreen(com.scare.app.presentation.exercise.squat.SquatExerciseUiState(), {}, cameraContent = {})
                        1 -> com.scare.app.ui.exercise.lunge.LungeExerciseScreen(com.scare.app.presentation.exercise.lunge.LungeExerciseUiState(), {}, cameraContent = {})
                        2 -> com.scare.app.ui.exercise.pushup.PushUpExerciseScreen(com.scare.app.presentation.exercise.pushup.PushUpExerciseUiState(), {}, cameraContent = {})
                        else -> com.scare.app.ui.exercise.plank.PlankExerciseScreen(com.scare.app.presentation.exercise.plank.PlankExerciseUiState(), {}, cameraContent = {})
                    }
                }
            }
        } }
        compose.onNodeWithTag("live_voice_toggle").assertIsOn().performClick()
        for (index in 1..3) {
            compose.runOnIdle { selected.value = index }
            compose.onNodeWithTag("live_voice_toggle").assertIsOff()
            compose.onNodeWithText("음성 꺼짐").assertExists()
        }
        compose.onNodeWithTag("live_voice_toggle").performClick()
        compose.runOnIdle { selected.value = 0 }
        compose.onNodeWithTag("live_voice_toggle").assertIsOn()
        compose.runOnIdle { assertTrue(engine.spoken.isEmpty()) }
    }
    @Test fun initializingStateAndOffTakePriority() {
        show(speech = RecordingSpeechEngine(SpeechEngineState.INITIALIZING))
        compose.onNodeWithText("음성 준비 중").assertExists()
        compose.onNodeWithTag("live_voice_toggle").performClick()
        compose.onNodeWithText("음성 꺼짐").assertExists()
    }
    @Test fun unavailableEngineStillAllowsOffAndVisualCorrection() {
        show(speech = RecordingSpeechEngine(SpeechEngineState.UNAVAILABLE))
        compose.onNodeWithText("음성 사용 불가").assertExists()
        compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertExists()
        compose.onNodeWithTag("live_voice_toggle").performClick()
        compose.onNodeWithText("음성 꺼짐").assertExists()
        compose.onNodeWithTag("live_action_PAUSE").assertIsEnabled()
    }
}
