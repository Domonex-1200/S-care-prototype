package com.scare.app.ui.exercise.squat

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
import com.scare.app.ui.exercise.live.revealLiveElement
import androidx.compose.ui.unit.dp
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.analysis.common.FrameAnalysisResult
import com.scare.app.analysis.common.PoseTrackingStatus
import com.scare.app.analysis.squat.SquatPhase
import com.scare.app.presentation.exercise.session.WorkoutUserEvent
import com.scare.app.presentation.exercise.squat.SquatExerciseUiState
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

class SquatNextSetButtonTest {
    @get:Rule val compose = createComposeRule()

    private fun controller() = WorkoutSessionController(
        RepetitionWorkoutGoal(ExerciseType.SQUAT, 3, 2),
        object : SessionClock {
            override fun utcNow(): Instant = Instant.EPOCH
            override fun monotonicNowMs(): Long = 0L
        }
    )

    @Test
    fun restingButtonIsEnabledAndEmitsNextSet() {
        val controller = controller()
        controller.start()
        val segment = checkNotNull(controller.state.measurementSegmentId)
        // UI fixture: the actual analyzer sequence is covered by the ViewModel JVM test.
        for (count in 0..3) {
            val sequence = count.toLong() + 1
            controller.onAnalysis(WorkoutAnalysisResult(
                segment, sequence,
                FrameAnalysisResult(ExerciseType.SQUAT, sequence * 10,
                    PoseTrackingStatus.TRACKING, SquatPhase.TOP, count, null, emptyList()),
                WorkoutTopEvidence(segment, sequence, sequence * 10, ExerciseType.SQUAT)
            ))
        }
        assertEquals(WorkoutSessionProgress.RESTING, controller.state.progress)
        val uiState = mutableStateOf(SquatExerciseUiState(session = controller.state))
        var clicked: WorkoutUserEvent? = null
        compose.setContent {
            SquatExerciseScreen(
                uiState = uiState.value,
                onEvent = {
                    clicked = it
                    if (it == WorkoutUserEvent.START_NEXT_SET) controller.startNextSet()
                    uiState.value = SquatExerciseUiState(session = controller.state)
                },
                modifier = Modifier.height(400.dp),
                cameraContent = {}
            )
        }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertIsEnabled()
            .revealLiveElement().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(WorkoutUserEvent.START_NEXT_SET, clicked)
            assertEquals(WorkoutSessionProgress.PREPARING, uiState.value.session?.progress)
            assertEquals(2, uiState.value.session?.currentSetNumber)
            assertEquals(0, uiState.value.session?.currentSetRepetitions)
            assertEquals(3, uiState.value.session?.totalRepetitions)
        }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
    }

    @Test
    fun readyButtonIsDisabled() {
        compose.setContent {
            SquatExerciseScreen(
                uiState = SquatExerciseUiState(session = controller().state),
                onEvent = {}, modifier = Modifier.height(400.dp), cameraContent = {}
            )
        }
        compose.onNodeWithTag("live_action_START_NEXT_SET").assertDoesNotExist()
    }
}
