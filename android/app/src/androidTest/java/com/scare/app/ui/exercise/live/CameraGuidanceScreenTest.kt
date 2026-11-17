package com.scare.app.ui.exercise.live

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.R
import com.scare.app.analysis.common.*
import com.scare.app.session.*
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.ui.theme.ScareTheme
import java.time.Instant
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CameraGuidanceScreenTest {
    @get:Rule val compose = createComposeRule()
    private val settings = testVoiceSettings(false)
    private val engine = RecordingSpeechEngine()
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val clock = object : SessionClock {
        override fun utcNow() = Instant.EPOCH
        override fun monotonicNowMs() = 0L
    }
    private val initial = WorkoutSessionController(RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2), clock).state
    private fun display(tracking: PoseTrackingStatus?, progress: WorkoutSessionProgress = WorkoutSessionProgress.MEASURING,
        error: Boolean = false) = repetitionLiveDisplay(initial.copy(progress = progress), tracking,
        if (error) listOf(PostureFeedback(object : FeedbackCode { override val value = "squat_too_shallow" }, FeedbackSeverity.ERROR, null)) else emptyList(), 1)
    private val current = mutableStateOf(display(null))
    private val events = mutableListOf<WorkoutUserEvent>()
    private var permissionClicks = 0
    @After fun close() { settings.close() }
    private fun show(small: Boolean = false) {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings, LocalCoachingSpeechEngineFactory provides { engine },
                LocalDensity provides Density(density.density, if (small) 2f else 1f)) {
                ExerciseLiveContent("스쿼트", current.value, events::add,
                    Modifier.width(if (small) 320.dp else 390.dp).height(if (small) 500.dp else 844.dp).testTag("guidance_root"),
                    cameraContent = { modifier -> Box(modifier.testTag("guidance_camera_slot"), contentAlignment = Alignment.Center) {
                        Button({ permissionClicks++ }, Modifier.testTag("permission_fixture")) { Text("카메라 권한 허용") }
                    } })
            }
        } }
    }
    private fun status(resource: Int) = compose.onNodeWithTag("live_tracking_guidance").assertTextEquals(resources.getString(resource))
    @Test fun pendingMissingLowConfidenceAndTrackingUseHonestDifferentMessages() {
        show(); status(R.string.camera_guide_pending)
        compose.runOnIdle { current.value = display(PoseTrackingStatus.NO_POSE, error = true) }
        status(R.string.camera_guide_no_pose)
        compose.onAllNodesWithText("조금 더 깊이 앉아 주세요.").assertCountEquals(0)
        compose.runOnIdle { current.value = display(PoseTrackingStatus.LOW_CONFIDENCE) }
        status(R.string.camera_guide_low_confidence)
        compose.runOnIdle { current.value = display(PoseTrackingStatus.TRACKING) }
        status(R.string.camera_guide_tracking)
        listOf("전신 인식 완료", "자세 정상", "운동 준비 완료").forEach { compose.onAllNodesWithText(it, substring = true).assertCountEquals(0) }
    }
    @Test fun preparationRecoveryPauseAndRestKeepExistingContracts() {
        current.value = display(PoseTrackingStatus.TRACKING, WorkoutSessionProgress.PREPARING, true)
        show(); status(R.string.camera_guide_preparing)
        compose.onAllNodesWithText("조금 더 깊이 앉아 주세요.").assertCountEquals(0)
        compose.runOnIdle { current.value = display(PoseTrackingStatus.TRACKING, error = true) }
        compose.onNodeWithTag("live_current_analysis").assertExists()
        compose.runOnIdle { current.value = display(PoseTrackingStatus.NO_POSE, error = true) }
        compose.onAllNodesWithText("조금 더 깊이 앉아 주세요.").assertCountEquals(0)
        compose.runOnIdle { current.value = display(PoseTrackingStatus.TRACKING) }
        compose.onAllNodesWithText("조금 더 깊이 앉아 주세요.").assertCountEquals(0)
        compose.runOnIdle { current.value = display(null, WorkoutSessionProgress.PAUSED) }
        compose.onNodeWithTag("live_camera_guidance").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertIsEnabled().performClick()
        compose.runOnIdle { current.value = display(null, WorkoutSessionProgress.RESTING) }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.RESUME, WorkoutUserEvent.START_NEXT_SET), events) }
    }
    @Test fun guideStaysOutsidePreviewAndPermissionControlRemainsClickable() {
        current.value = display(null, WorkoutSessionProgress.PREPARING)
        show()
        val camera = compose.onNodeWithTag("live_camera").fetchSemanticsNode().boundsInRoot
        val guide = compose.onNodeWithTag("live_camera_guidance").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(guide.top >= camera.bottom)
        compose.onNodeWithTag("permission_fixture").assertIsDisplayed().performClick()
        val root = compose.onNodeWithTag("guidance_root").fetchSemanticsNode().boundsInRoot
        val action = compose.onNodeWithTag("live_action_PAUSE").revealLiveElement().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(action.bottom <= root.bottom)
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, permissionClicks) }
    }
    @Test fun smallViewportLargeFontCanReachGuideMetricsAndActions() {
        show(small = true)
        compose.onNodeWithTag("live_camera_guidance").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("live_framing_guidance").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("live_metrics").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("live_action_PAUSE").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }
    @Test fun readyGuideDoesNotCreatePreviewAndStartStillUsesUserEvent() {
        current.value = display(null, WorkoutSessionProgress.READY)
        show(); status(R.string.camera_guide_before_start)
        compose.onNodeWithTag("guidance_camera_slot").assertDoesNotExist()
        compose.onNodeWithTag("live_action_START").performClick()
        compose.runOnIdle { assertEquals(listOf(WorkoutUserEvent.START), events) }
    }
    @Test fun eachExerciseScreenUsesTheSameGuidanceWithoutNewCameraOwnership() {
        val selected = mutableStateOf(ExerciseType.SQUAT)
        val sessions = listOf(ExerciseType.SQUAT, ExerciseType.LUNGE, ExerciseType.PUSH_UP).associateWith {
            WorkoutSessionController(RepetitionWorkoutGoal(it, 3, 2), clock).state.copy(progress = WorkoutSessionProgress.PREPARING)
        }
        compose.setContent { ScareTheme {
            CompositionLocalProvider(LocalVoiceCoachingSettings provides settings, LocalCoachingSpeechEngineFactory provides { engine }) {
                when (selected.value) {
                    ExerciseType.SQUAT -> com.scare.app.ui.exercise.squat.SquatExerciseScreen(
                        com.scare.app.presentation.exercise.squat.SquatExerciseUiState(session = sessions[ExerciseType.SQUAT]), {}, cameraContent = {})
                    ExerciseType.LUNGE -> com.scare.app.ui.exercise.lunge.LungeExerciseScreen(
                        com.scare.app.presentation.exercise.lunge.LungeExerciseUiState(session = sessions[ExerciseType.LUNGE]), {}, cameraContent = {})
                    ExerciseType.PUSH_UP -> com.scare.app.ui.exercise.pushup.PushUpExerciseScreen(
                        com.scare.app.presentation.exercise.pushup.PushUpExerciseUiState(session = sessions[ExerciseType.PUSH_UP]), {}, cameraContent = {})
                    ExerciseType.PLANK -> com.scare.app.ui.exercise.plank.PlankExerciseScreen(
                        com.scare.app.presentation.exercise.plank.PlankExerciseUiState(session = com.scare.app.presentation.exercise.plank.PlankSessionState(
                            progress = WorkoutSessionProgress.PREPARING)), {}, cameraContent = {})
                }
            }
        } }
        ExerciseType.entries.forEach { type ->
            compose.runOnIdle { selected.value = type }
            compose.onNodeWithTag("live_framing_guidance").assertTextEquals(resources.getString(
                com.scare.app.ui.exercise.exerciseCameraGuideResource(type)))
            compose.onNodeWithTag("live_action_PAUSE").assertIsEnabled()
        }
    }
}
