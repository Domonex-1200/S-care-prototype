package com.scare.app.ui.exercise.live

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.analysis.common.*
import com.scare.app.presentation.exercise.plank.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.*
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LiveV2Test {
    @get:Rule val compose = createComposeRule()
    private val engine = RecordingSpeechEngine()
    private val voiceSettings = testVoiceSettings()
    @org.junit.After fun closeSettings() { voiceSettings.close() }
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private fun state() = WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 10, 3), clock).state
    private fun display(progress: WorkoutSessionProgress = WorkoutSessionProgress.MEASURING,
        timestamp: Long = 1, code: String? = null) = repetitionLiveDisplay(state().copy(progress = progress,
        currentSetRepetitions = 4, completedSetRepetitions = if (progress == WorkoutSessionProgress.RESTING) listOf(10) else emptyList(),
        durationMs = 125000, measurementSegmentId = 1), PoseTrackingStatus.TRACKING,
        if (code == null) emptyList() else listOf(PostureFeedback(object : FeedbackCode { override val value: String = requireNotNull(code) },
            FeedbackSeverity.ERROR, null)), timestamp)
    private val current = mutableStateOf(display())
    private val visible = mutableStateOf(true)
    private val events = mutableListOf<WorkoutUserEvent>()
    private fun show(small: Boolean = false, speech: RecordingSpeechEngine = engine,
        restSeconds: Int = 30, automaticStart: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalVoiceCoachingSettings provides voiceSettings, LocalCoachingSpeechEngineFactory provides { speech },
                LocalSetRestOptions provides SetRestOptions(restSeconds, automaticStart),
                LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                if (visible.value) ExerciseLiveContent(if (current.value.plankTimer != null) "플랭크" else "스쿼트", current.value, { events.add(it) },
                    Modifier.width(if (small) 320.dp else 390.dp).height(if (small) 500.dp else 844.dp).testTag("live_v2_root"),
                    cameraContent = { Box(it.testTag("real_camera_slot")) })
            }
        } }
    }
    @Test fun voiceToggleStaysInTheSamePositionAcrossSpeechStates() {
        current.value = display(WorkoutSessionProgress.PAUSED)
        show(small = true)
        val toggle = compose.onNodeWithTag("live_voice_toggle")
        val original = toggle.revealLiveElement().fetchSemanticsNode().boundsInRoot.left
        compose.runOnIdle { engine.speak("연습") }
        compose.onNodeWithText("음성 안내 중").assertExists()
        assertEquals(original, toggle.fetchSemanticsNode().boundsInRoot.left, 0.01f)
        compose.runOnIdle { engine.finish() }
        assertEquals(original, toggle.fetchSemanticsNode().boundsInRoot.left, 0.01f)
    }

    @Test fun configuredRestShowsSixSecondsAndAutomaticallyRequestsNextSet() {
        current.value = display(WorkoutSessionProgress.RESTING)
        show(restSeconds = 6, automaticStart = true)
        compose.onNodeWithTag("live_rest_timer").revealLiveElement().assertTextEquals("휴식 · 6초 남음")
        compose.waitUntil(10_000L) {
            WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY in events
        }
        compose.runOnIdle { assertEquals(1, events.count { it == WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY }) }
    }

    @Test fun manualRestUsesConfiguredTimeAndWaitsForNextSetButton() {
        current.value = display(WorkoutSessionProgress.RESTING)
        show(restSeconds = 5)
        val timer = compose.onNodeWithTag("live_rest_timer").revealLiveElement()
        timer.assertTextEquals("휴식 · 5초 남음")
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithText("휴식 완료 · 다음 세트 시작을 눌러 주세요").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { assertFalse(WorkoutUserEvent.START_NEXT_SET_AUTOMATICALLY in events) }
        compose.onNodeWithTag("live_action_START_NEXT_SET").revealLiveElement().performClick()
        compose.runOnIdle { assertTrue(WorkoutUserEvent.START_NEXT_SET in events) }
    }
    private fun screenshot(name: String) {
        val bitmap = compose.onNodeWithTag("live_v2_root").captureToImage().asAndroidBitmap()
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "live-v2-final")
        directory.mkdirs()
        File(directory, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    private fun assertWithinRoot(tag: String) {
        val root = compose.onNodeWithTag("live_v2_root").fetchSemanticsNode().boundsInRoot
        val node = compose.onNodeWithTag(tag).revealLiveElement().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("$tag clipped", node.top >= root.top && node.bottom <= root.bottom && node.left >= root.left && node.right <= root.right)
    }
    @Test fun sixStatesKeepCoreInformationAndControlsReachableInViewport() {
        show()
        val cases = listOf(
            Triple(display(), "live-v2-measuring.png", WorkoutUserEvent.PAUSE),
            Triple(display(timestamp = 2, code = "squat_knee_inward"), "live-v2-correction.png", WorkoutUserEvent.PAUSE),
            Triple(display(WorkoutSessionProgress.PAUSED), "live-v2-paused.png", WorkoutUserEvent.RESUME),
            Triple(display(WorkoutSessionProgress.EXIT_CONFIRMING), "live-v2-exit.png", WorkoutUserEvent.CONTINUE_WORKOUT),
            Triple(display(WorkoutSessionProgress.RESTING), "live-v2-rest.png", WorkoutUserEvent.START_NEXT_SET))
        cases.forEach { (value, name, event) ->
            compose.runOnIdle { current.value = value }
            compose.onAllNodes(hasScrollAction()).assertCountEquals(if (value.mode == LiveScreenMode.CAMERA) 0 else 1)
            assertWithinRoot("live_status"); assertWithinRoot("live_voice_status"); assertWithinRoot("live_metrics")
            assertWithinRoot("live_action_$event")
            compose.onNodeWithTag("live_action_$event").assertHeightIsAtLeast(48.dp)
            if (value.mode == LiveScreenMode.CAMERA) {
                compose.onNodeWithTag("real_camera_slot").assertExists()
                compose.onNodeWithContentDescription("실시간 운동 카메라 및 자세 분석 영역").assertExists()
            }
            else { compose.onNodeWithTag("live_state_panel").assertExists(); compose.onNodeWithTag("real_camera_slot").assertDoesNotExist() }
            if (value.progress == WorkoutSessionProgress.EXIT_CONFIRMING)
                compose.onNodeWithTag("live_action_SAVE_AND_EXIT").assertDoesNotExist()
            screenshot(name)
        }
        compose.runOnIdle { current.value = plankLiveDisplay(PlankSessionState(progress = WorkoutSessionProgress.MEASURING,
            config = PlankSessionConfig(PlankWorkoutGoal(30000, 3)), currentSetHoldDurationMs = 25000),
            PoseTrackingStatus.TRACKING, emptyList(), 10) }
        compose.onNodeWithTag("live_plank_timer").assertTextEquals("00:25")
        compose.onNodeWithText("00:30").assertExists()
        compose.onAllNodesWithText("회", substring = true).assertCountEquals(0)
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        screenshot("live-v2-plank.png")
    }
    @Test fun repeatedFramesAndRecompositionDedupeWhileFreshChangesSpeakAndDisposeClosesOnce() {

        current.value = display(code = "squat_knee_inward")
        show()
        compose.runOnIdle { assertTrue(engine.spoken.isEmpty()); current.value = display(timestamp = 2, code = "squat_knee_inward") }
        compose.runOnIdle { assertEquals(1, engine.spoken.size) }
        repeat(5) { index -> compose.runOnIdle { current.value = display(timestamp = index + 2L, code = "squat_knee_inward") } }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); engine.finish(); current.value = display(timestamp = 10, code = "squat_too_shallow") }
        compose.runOnIdle { assertEquals(2, engine.spoken.size); current.value = display(WorkoutSessionProgress.PAUSED, 10, "squat_too_shallow") }
        compose.onNodeWithText("음성 대기").assertExists()
        compose.runOnIdle {
            assertTrue(engine.stops > 0)
            current.value = display(WorkoutSessionProgress.PREPARING, 10, "squat_too_shallow")
        }
        compose.runOnIdle { assertEquals(2, engine.spoken.size); current.value = display(timestamp = 11, code = "squat_too_shallow") }
        var before = 0
        compose.runOnIdle { assertEquals(3, engine.spoken.size); before = engine.stops; visible.value = false }
        compose.runOnIdle { assertEquals(before + 1, engine.stops); assertEquals(1, engine.shutdowns); assertEquals(1, engine.initializations) }
    }
    @Test fun unavailableSpeechDoesNotBlockVisualFeedbackOrPause() {
        val unavailable = RecordingSpeechEngine(SpeechEngineState.UNAVAILABLE)
        current.value = display(code = "squat_too_shallow")
        show(speech = unavailable)
        compose.onNodeWithText("음성 사용 불가").assertExists()
        compose.onNodeWithText("조금 더 깊이 앉아 주세요.").assertExists()
        compose.onNodeWithTag("live_action_PAUSE").performClick()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.PAUSE), events); assertTrue(unavailable.spoken.isEmpty()) }
    }
    @Test fun smallViewportLargeFontCanReachMetricsAndManualNextWithoutClippingActions() {
        current.value = display(WorkoutSessionProgress.RESTING)
        show(small = true, speech = RecordingSpeechEngine(SpeechEngineState.UNAVAILABLE))
        assertWithinRoot("live_voice_status"); assertWithinRoot("live_status")
        compose.onNodeWithTag("live_action_START_NEXT_SET").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("live_metrics").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.START_NEXT_SET), events); assertTrue(engine.spoken.isEmpty()) }
    }
    @Test fun neutralAndTrackingLossNeverInventGoodPostureOrSpeakOldFeedback() {
        show()
        compose.onNodeWithText("분석 중").assertExists()
        listOf("좋아요", "정상 자세", "정확한 자세").forEach { compose.onAllNodesWithText(it, substring = true).assertCountEquals(0) }
        compose.runOnIdle { assertTrue(engine.spoken.isEmpty()); current.value = display(timestamp = 2, code = "squat_knee_inward") }
        compose.runOnIdle {
            assertEquals(1, engine.spoken.size)
            current.value = repetitionLiveDisplay(state().copy(progress = WorkoutSessionProgress.MEASURING),
                PoseTrackingStatus.NO_POSE, listOf(PostureFeedback(object : FeedbackCode { override val value = "squat_knee_inward" },
                    FeedbackSeverity.ERROR, null)), 3)
        }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); assertTrue(engine.stops > 0) }
    }
    @Test fun backgroundReturnRequiresNewAnalysisEvenWhenFeedbackChangedWhileStopped() {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        current.value = display(code = "squat_knee_inward")
        compose.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides voiceSettings, LocalLifecycleOwner provides owner, LocalCoachingSpeechEngineFactory provides { engine }) {
                ExerciseLiveContent("스쿼트", current.value, {}, cameraContent = {})
            }
        } }
        compose.runOnIdle { current.value = display(timestamp = 2, code = "squat_knee_inward") }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); owner.registry.currentState = Lifecycle.State.CREATED }
        compose.runOnIdle { current.value = display(timestamp = 3, code = "squat_too_shallow") }
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.runOnIdle { assertEquals(1, engine.spoken.size); current.value = display(timestamp = 4, code = "squat_too_shallow") }
        compose.runOnIdle { assertEquals(2, engine.spoken.size) }
    }
    @Test fun savedLogicalDedupeSurvivesCompositionRecreationWithoutRetainingEngine() {
        val restoration = StateRestorationTester(compose)
        val engines = mutableListOf<RecordingSpeechEngine>()
        val restoredDisplay = mutableStateOf(display(code = "squat_knee_inward"))
        val factory: (android.content.Context) -> CoachingSpeechEngine = { RecordingSpeechEngine().also { engines.add(it) } }
        restoration.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides voiceSettings, LocalCoachingSpeechEngineFactory provides factory) {
                ExerciseLiveContent("스쿼트", restoredDisplay.value, {}, cameraContent = {})
            }
        } }
        compose.runOnIdle { assertTrue(engines.single().spoken.isEmpty()); restoredDisplay.value = display(timestamp = 2, code = "squat_knee_inward") }
        compose.runOnIdle { assertEquals(1, engines.single().spoken.size) }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(2, engines.size)
            assertEquals(1, engines.first().shutdowns)
            assertTrue(engines.last().spoken.isEmpty())
        }
    }
    @Test fun stopSaveDelayedF2AndRecreationRequireRealF3BeforeSpeech() {
        class Owner : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        val before = Owner()
        val after = Owner()
        compose.runOnIdle {
            before.registry.currentState = Lifecycle.State.RESUMED
            after.registry.currentState = Lifecycle.State.RESUMED
        }
        val owner = mutableStateOf<LifecycleOwner>(before)
        val frame = mutableStateOf(display(timestamp = 0))
        val engines = mutableListOf<RecordingSpeechEngine>()
        val factory: (android.content.Context) -> CoachingSpeechEngine = {
            val first = engines.isEmpty()
            RecordingSpeechEngine(onShutdown = {
                if (first) {
                    // StateRestorationTester saves F1 before disposing its composition.
                    // Deliver the retained ViewModel's delayed F2 after that save, before restore.
                    frame.value = display(timestamp = 2, code = "squat_knee_inward")
                    owner.value = after
                }
            }).also { engines.add(it) }
        }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides voiceSettings, LocalLifecycleOwner provides owner.value,
                LocalCoachingSpeechEngineFactory provides factory) {
                ExerciseLiveContent("스쿼트", frame.value, {}, cameraContent = {})
            }
        } }
        compose.runOnIdle { frame.value = display(timestamp = 1, code = "squat_knee_inward") }
        compose.runOnIdle {
            assertEquals(1, engines.sumOf { it.spoken.size })
            before.registry.currentState = Lifecycle.State.CREATED // ON_STOP establishes F1.
        }
        compose.runOnIdle { assertTrue(engines.single().stops > 0) }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(2, engines.size)
            assertEquals(display(timestamp = 2).analysisFrameKey, frame.value.analysisFrameKey)
            assertEquals(1, engines.first().shutdowns)
            assertEquals(1, engines.sumOf { it.spoken.size })
            // A duration-only redraw keeps F2 unchanged and must not release the barrier.
            frame.value = frame.value.copy(primaryMetrics = frame.value.primaryMetrics.mapIndexed { index, metric ->
                if (index == 2) metric.copy(value = "02:06") else metric
            })
        }
        compose.runOnIdle {
            assertTrue(engines.last().spoken.isEmpty())
            frame.value = display(timestamp = 3, code = "squat_knee_inward")
        }
        compose.runOnIdle {
            assertEquals(2, engines.sumOf { it.spoken.size })
            assertEquals(1, engines.last().spoken.size)
        }
    }
}
