package com.scare.app.ui.exercise.plank

import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.PoseQualityThresholds
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseLandmark
import com.scare.app.pose.PosePoint
import com.scare.app.presentation.exercise.plank.PlankExerciseViewModel
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutSessionProgress
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlankExerciseScreenTest {
    @get:Rule val compose = createComposeRule()
    private var lastEvent: WorkoutUserEvent? = null
    private val vm = PlankExerciseViewModel().also {
        it.configureSession(object : SessionClock {
            override fun utcNow(): Instant = Instant.EPOCH
            override fun monotonicNowMs() = 0L
        }, PoseQualityThresholds(0.5f, 0.5f))
    }

    private fun show() {
        compose.setContent {
            PlankExerciseScreen(vm.uiState, onEvent = { event ->
                lastEvent = event
                vm.onUserEvent(event)
            }, modifier = Modifier.height(400.dp), cameraContent = {})
        }
    }

    @Test fun explicitStartPauseResumeUsesViewModelEventsAndMasksStaleAnalysis() {
        show()
        compose.onNodeWithTag("live_action_START").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.START, lastEvent)
            assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress)
        }
        compose.onNodeWithTag("live_action_START").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertDoesNotExist()
        compose.onNodeWithText("TOP").assertDoesNotExist()
        compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        compose.onNodeWithTag("live_action_PAUSE").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals(WorkoutSessionProgress.PAUSED, vm.uiState.session?.progress) }
        compose.onNodeWithTag("live_action_PAUSE").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals(WorkoutSessionProgress.PREPARING, vm.uiState.session?.progress) }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
    }

    @Test fun pauseRetainsAcceptedHoldAndResumeHidesPreviousHoldingPhase() {
        compose.runOnIdle {
            vm.onUserEvent(WorkoutUserEvent.START)
            feed(1000); feed(2200)
        }
        show()
        compose.onNodeWithText("1.2 초").performScrollTo().assertExists()
        compose.onNodeWithTag("live_current_analysis").assertExists()
        compose.onNodeWithTag("live_action_PAUSE").performScrollTo().performClick()
        compose.onNodeWithText("TOP").assertDoesNotExist()
        compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        compose.onNodeWithTag("live_session_notice").assertExists()
        compose.onNodeWithText("1.2 초").assertExists()
        compose.onNodeWithTag("live_action_RESUME").performScrollTo().performClick()
        compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        compose.runOnIdle { feed(20000) }
        compose.onNodeWithText("1.2 초").assertExists()
        compose.runOnIdle { feed(21000) }
        compose.onNodeWithText("2.2 초").assertExists()
        compose.onNodeWithTag("live_action_REQUEST_EXIT").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.REQUEST_EXIT, lastEvent)
            assertEquals(WorkoutSessionProgress.EXIT_CONFIRMING, vm.uiState.session?.progress)
        }
    }

    private fun feed(timestamp: Long) {
        val points = listOf(
            Triple(PoseLandmark.LEFT_SHOULDER, 0.3f, 0.4f),
            Triple(PoseLandmark.LEFT_ELBOW, 0.3f, 0.5f),
            Triple(PoseLandmark.LEFT_WRIST, 0.4f, 0.5f),
            Triple(PoseLandmark.LEFT_HIP, 0.5f, 0.4f),
            Triple(PoseLandmark.LEFT_KNEE, 0.65f, 0.4f),
            Triple(PoseLandmark.LEFT_ANKLE, 0.8f, 0.4f)
        ).associate { (landmark, x, y) -> landmark to PosePoint(landmark, x, y, 0f, 0.9f, 0.9f) }
        vm.onSourcedPoseFrame(PoseFrame(timestamp, points, 1000, 1000), vm.capturePoseInput(timestamp))
    }
}
