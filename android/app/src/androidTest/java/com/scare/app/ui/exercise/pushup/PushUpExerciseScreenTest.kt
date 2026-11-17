package com.scare.app.ui.exercise.pushup

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.pushup.PushUpPhase
import com.scare.app.presentation.exercise.pushup.PushUpExerciseUiState
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.session.RepetitionWorkoutGoal
import com.scare.app.session.SessionClock
import com.scare.app.session.WorkoutAnalysisResult
import com.scare.app.session.WorkoutSessionController
import com.scare.app.session.WorkoutSessionProgress
import com.scare.app.session.WorkoutTopEvidence
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PushUpExerciseScreenTest {
    @get:Rule val compose = createComposeRule()
    private var lastEvent: WorkoutUserEvent? = null

    private fun controller() = WorkoutSessionController(
        RepetitionWorkoutGoal(ExerciseType.PUSH_UP, 3, 2),
        object : SessionClock {
            override fun utcNow(): Instant = Instant.EPOCH
            override fun monotonicNowMs(): Long = 0L
        }
    )

    private fun show(controller: WorkoutSessionController) {
        // Retained diagnostics deliberately exercise the screen's stale-value masking.
        val state = mutableStateOf(PushUpExerciseUiState(
            trackingStatus = PoseTrackingStatus.TRACKING,
            phase = PushUpPhase.TOP,
            repetitionCount = controller.state.totalRepetitions,
            session = controller.state
        ))
        compose.setContent {
            PushUpExerciseScreen(
                uiState = state.value,
                onEvent = { event ->
                    lastEvent = event
                    when (event) {
                        WorkoutUserEvent.START -> controller.start()
                        WorkoutUserEvent.PAUSE -> controller.pause()
                        WorkoutUserEvent.RESUME -> controller.resume()
                        WorkoutUserEvent.START_NEXT_SET -> controller.startNextSet()
                        WorkoutUserEvent.REQUEST_EXIT -> controller.requestExit()
                        else -> error("Unexpected event in this UI test: $event")
                    }
                    state.value = state.value.copy(
                        repetitionCount = controller.state.totalRepetitions, session = controller.state
                    )
                },
                modifier = Modifier.height(400.dp),
                cameraContent = {}
            )
        }
    }

    @Test
    fun startPauseAndResumeFollowExistingProgressAndHideStalePhase() {
        val controller = controller()
        show(controller)
        compose.onNodeWithTag("live_action_START").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.START, lastEvent)
            assertEquals(WorkoutSessionProgress.PREPARING, controller.state.progress)
        }
        compose.onNodeWithTag("live_action_START").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertDoesNotExist()
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
        compose.onNodeWithTag("live_current_analysis").assertDoesNotExist()
        compose.onNodeWithText("TOP").assertDoesNotExist()
        compose.onNodeWithTag("live_action_PAUSE").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals(WorkoutSessionProgress.PAUSED, controller.state.progress) }
        compose.onNodeWithTag("live_action_PAUSE").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.RESUME, lastEvent)
            assertEquals(WorkoutSessionProgress.PREPARING, controller.state.progress)
        }
    }

    @Test
    fun nextSetIsEnabledOnlyAtRestAndKeepsRecognizedTotal() {
        val controller = controller()
        controller.start()
        val segment = checkNotNull(controller.state.measurementSegmentId)
        // Analyzer behavior is covered with actual PoseFrames in the ViewModel JVM tests.
        for (count in 0..3) {
            val seq = count.toLong() + 1
            controller.onAnalysis(WorkoutAnalysisResult(
                segment, seq,
                FrameAnalysisResult(ExerciseType.PUSH_UP, seq * 10, PoseTrackingStatus.TRACKING,
                    PushUpPhase.TOP, count, null, emptyList()),
                WorkoutTopEvidence(segment, seq, seq * 10, ExerciseType.PUSH_UP)
            ))
        }
        assertEquals(WorkoutSessionProgress.RESTING, controller.state.progress)
        show(controller)
        compose.onNodeWithTag("live_action_START").assertDoesNotExist()
        compose.onNodeWithTag("live_action_PAUSE").assertDoesNotExist()
        compose.onNodeWithTag("live_action_RESUME").assertDoesNotExist()
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertIsEnabled()
            .performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.START_NEXT_SET, lastEvent)
            assertEquals(WorkoutSessionProgress.PREPARING, controller.state.progress)
            assertEquals(2, controller.state.currentSetNumber)
            assertEquals(0, controller.state.currentSetRepetitions)
            assertEquals(3, controller.state.totalRepetitions)
        }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
        compose.onNodeWithTag("live_action_REQUEST_EXIT").assertIsEnabled().performScrollTo().performClick()
        compose.runOnIdle { assertEquals(WorkoutUserEvent.REQUEST_EXIT, lastEvent) }
    }
}
